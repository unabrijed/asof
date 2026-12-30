package proof.connect

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Currency
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// A sealed log: an append-only chain of signed commitments. verify_seal.py documents and checks the same format.
// Entry i signs "asof-seal-v1" | previous | i | time | commit. previous is the SHA-256 of the entry before,
// or of the public key for entry 0. commit hides the data until its Opening is shown.
internal class Sealed(val time:Long,val commit:ByteArray,val sig:ByteArray)
internal class Opening(val salt:ByteArray,val data:ByteArray)

internal object Seal {
    private val p256=byteArrayOf(0x30,0x59,0x30,0x13,0x06,0x07,0x2a,0x86.toByte(),0x48,0xce.toByte(),0x3d,0x02,0x01,
        0x06,0x08,0x2a,0x86.toByte(),0x48,0xce.toByte(),0x3d,0x03,0x01,0x07,0x03,0x42,0x00)
    private fun sha(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes)
    private fun message(previous:ByteArray,index:Int,time:Long,commit:ByteArray):ByteArray {
        require(time>=0 && commit.size==32)
        return ByteBuffer.allocate(92).put("asof-seal-v1".toByteArray(Charsets.US_ASCII)).put(previous)
            .putLong(index.toLong()).putLong(time).put(commit).array()
    }

    fun commit(opening:Opening):ByteArray {
        require(opening.salt.size==32)
        return Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(opening.salt,"HmacSHA256")); doFinal(opening.data) }
    }

    // Returns the head. Throws if an entry was changed, reordered, removed from the middle or signed by another key.
    // A log cut short at the end still verifies: compare the head with one seen earlier to catch that.
    // ponytail: checks every signature on each call. Cache the verified head if a log reaches thousands of entries.
    fun verify(key:ByteArray,chain:List<Sealed>):ByteArray {
        require(key.size==91 && key.copyOf(p256.size).contentEquals(p256))
        val public=KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(key))
        var previous=sha(key)
        chain.forEachIndexed { i,entry ->
            val signed=message(previous,i,entry.time,entry.commit)
            check(Signature.getInstance("SHA256withECDSA").run { initVerify(public); update(signed); verify(entry.sig) })
            previous=sha(signed)
        }
        return previous
    }

    // Never extends a log that does not verify. The clock is recorded, not trusted: a backwards step is kept as evidence.
    fun append(key:ByteArray,chain:List<Sealed>,time:Long,opening:Opening,sign:(ByteArray)->ByteArray):Sealed {
        val commit=commit(opening)
        return Sealed(time,commit,sign(message(verify(key,chain),chain.size,time,commit)))
    }

    fun manual(country:String,bank:String,currency:Currency,minor:Long):ByteArray=json.writeValueAsBytes(linkedMapOf(
        "kind" to "manual","country" to country,"bank" to bank,"currency" to currency.currencyCode,"amount" to currency.amount(minor)))

    // A balance the app fetched itself: the bank, its country and the service it came through. holder and number are
    // the account holder's name and the account number as the bank's reply gave them, or empty. account is the
    // provider's own id for the account. reply is the SHA-256 of the reply as stored, so the original can be matched
    // to this entry later. signed says whether the bank signed that reply.
    // Every connection today is a sandbox, and the practice bank contacts nobody.
    fun fetched(bank:Bank,reading:Reading,reply:Reply):ByteArray=json.writeValueAsBytes(linkedMapOf<String,Any>(
        "kind" to "bank","environment" to (if(bank==Bank.DEMO) "practice" else "sandbox"),
        "country" to bank.region,"bank" to bank.bankName,"source" to bank.title,
        "holder" to reading.holder,"number" to reading.number,"account" to reading.account,
        "currency" to (reading.currency ?: bank.currency),"amount" to reading.amount(),
        "reply" to sha(reply.bytes).joinToString("") { "%02x".format(it) },"signed" to reply.signature.isNotEmpty()))

    // Every entry travels, so the chain can be checked. Only the opened ones reveal their data.
    fun export(key:ByteArray,chain:List<Sealed>,opened:Map<Int,Opening>):ByteArray {
        verify(key,chain)
        opened.forEach { (i,opening) -> require(commit(opening).contentEquals(chain[i].commit)) }
        return json.writerWithDefaultPrettyPrinter().writeValueAsBytes(linkedMapOf("format" to "asof-seal/1","key" to key.base64(),
            "entries" to chain.map { linkedMapOf("time" to it.time,"commit" to it.commit.base64(),"sig" to it.sig.base64()) },
            "opened" to opened.toSortedMap().map { (i,o) -> i.toString() to linkedMapOf("salt" to o.salt.base64(),"data" to o.data.base64()) }.toMap()))
    }
}

// The log as the phone keeps it. Every entry stays, so the chain can always be checked.
// An opening is kept only while the reading it describes is kept. owner is the connection it belongs to.
internal class Held(val entry:Sealed,val owner:String,val opening:Opening?)
// ponytail: one stored blob, rewritten and fully verified on each save. Split it if a log passes a few thousand entries.
internal class SealLog(val key:ByteArray,val held:List<Held>) {
    val chain get()=held.map { it.entry }
    fun add(owner:String,time:Long,data:ByteArray,sign:(ByteArray)->ByteArray):SealLog {
        val opening=Opening(ByteArray(32).also { SecureRandom().nextBytes(it) },data)
        return SealLog(key,held+Held(Seal.append(key,chain,time,opening,sign),owner,opening))
    }
    fun forget(gone:(Held)->Boolean)=SealLog(key,held.map { if(it.opening!=null && gone(it)) Held(it.entry,"",null) else it })
    private fun find(owner:String,time:Long)=held.indexOfLast { it.owner==owner && it.entry.time==time && it.opening!=null }
    // Call on a verified chain. True when the sealed entry for this reading says exactly this.
    fun holds(owner:String,time:Long,data:ByteArray)=find(owner,time).let { i ->
        i>=0 && held[i].opening!!.data.contentEquals(data) && Seal.commit(held[i].opening!!).contentEquals(held[i].entry.commit) }
    // The whole chain, showing only this reading.
    fun export(owner:String,time:Long):ByteArray {
        val i=find(owner,time)
        require(i>=0)
        return Seal.export(key,chain,mapOf(i to held[i].opening!!))
    }
    fun encode():Map<String,Any> = mapOf("key" to key.base64(),"entries" to held.map { h ->
        mapOf("time" to h.entry.time,"commit" to h.entry.commit.base64(),"sig" to h.entry.sig.base64(),"owner" to h.owner,
            "salt" to (h.opening?.salt?.base64() ?: ""),"data" to (h.opening?.data?.base64() ?: "")) })
    companion object {
        fun decode(node:com.fasterxml.jackson.databind.JsonNode)=SealLog(node.text("key").bytes64(),node.list("entries").map {
            Held(Sealed(it.integer("time"),it.text("commit").bytes64(),it.text("sig").bytes64()),it.text("owner"),
                it.text("salt").takeIf { s -> s.isNotEmpty() }?.let { s -> Opening(s.bytes64(),it.text("data").bytes64()) }) })
    }
}
