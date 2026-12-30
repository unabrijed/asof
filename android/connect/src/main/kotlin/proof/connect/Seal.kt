package proof.connect

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.MessageDigest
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

    fun manual(bank:String,currency:Currency,minor:Long):ByteArray=json.writeValueAsBytes(linkedMapOf(
        "kind" to "manual","bank" to bank,"currency" to currency.currencyCode,"amount" to currency.amount(minor)))

    // Every entry travels, so the chain can be checked. Only the opened ones reveal their data.
    fun export(key:ByteArray,chain:List<Sealed>,opened:Map<Int,Opening>):ByteArray {
        verify(key,chain)
        opened.forEach { (i,opening) -> require(commit(opening).contentEquals(chain[i].commit)) }
        return json.writerWithDefaultPrettyPrinter().writeValueAsBytes(linkedMapOf("format" to "asof-seal/1","key" to key.base64(),
            "entries" to chain.map { linkedMapOf("time" to it.time,"commit" to it.commit.base64(),"sig" to it.sig.base64()) },
            "opened" to opened.toSortedMap().map { (i,o) -> i.toString() to linkedMapOf("salt" to o.salt.base64(),"data" to o.data.base64()) }.toMap()))
    }
}
