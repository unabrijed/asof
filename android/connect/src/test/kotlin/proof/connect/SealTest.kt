package proof.connect

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

class SealTest {
    private val pair=KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val key=pair.public.encoded
    private fun sign(bytes:ByteArray)=Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(bytes); sign() }
    private fun opening(i:Int,amount:Long)=Opening(ByteArray(32) { i.toByte() },Seal.fetched(Bank.STARLING,Reading("sample",amount),Reply("{}".toByteArray())))
    private val day=86_400_000L
    private val t0=1798618440000
    private val openings=listOf(opening(0,126040),opening(1,125190),opening(2,120416))
    private val chain=openings.foldIndexed(emptyList<Sealed>()) { i,log,o -> log+Seal.append(key,log,t0+(i-2)*day,o,::sign) }
    private fun rejected(log:List<Sealed>,with:ByteArray=key) { assertThrows(Exception::class.java) { Seal.verify(with,log) } }

    @Test fun everyEditBreaksTheChain() {
        val head=Seal.verify(key,chain)
        fun edit(i:Int,time:Long=chain[i].time,commit:ByteArray=chain[i].commit)=chain.toMutableList().also { it[i]=Sealed(time,commit,chain[i].sig) }
        rejected(edit(2,time=chain[2].time-1))
        rejected(edit(1,commit=Seal.commit(opening(1,925190))))
        rejected(chain.drop(1))
        rejected(listOf(chain[1],chain[0],chain[2]))
        rejected(chain,KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair().public.encoded)
        rejected(chain,KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }.generateKeyPair().public.encoded)
        // Cutting the end off still verifies. Only a head saved earlier shows it.
        assertFalse(head.contentEquals(Seal.verify(key,chain.dropLast(1))))
    }

    @Test fun aTamperedLogIsNeverExtended() {
        val forged=chain.dropLast(1)+Sealed(chain[2].time,Seal.commit(opening(2,920416)),chain[2].sig)
        assertThrows(Exception::class.java) { Seal.append(key,forged,t0+day,opening(3,1),::sign) }
    }

    @Test fun commitmentsHideAndBind() {
        assertArrayEquals(chain[2].commit,Seal.commit(openings[2]))
        assertFalse(chain[2].commit.contentEquals(Seal.commit(Opening(ByteArray(32),openings[2].data))))
        assertThrows(Exception::class.java) { Seal.export(key,chain,mapOf(2 to openings[1])) }
    }

    // Written by test_verify_seal.py with openssl, so both implementations must agree.
    @Test fun verifiesALogWrittenByThePythonImplementation() {
        val file=parse("""{"format": "asof-seal/1", "key": "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEj2Fbj/9VU7El46/jHaqTCcMzlbkGo+0Kq1duODAKFNuZ4NrW8OMTR+rbVEAqPrXwee+EYnvDxPNDk2pbQusk3w==", "entries": [{"time": 1798532040000, "commit": "naFz9bLwoknLvgp4H2WtViZi/H6a2hqbfGTvWq4qmp0=", "sig": "MEUCIQCGnIDf+T4r8/rO17+8yo6Capv09jjzIXWuIwmchpiNWAIgG0DXGYJZRaIl4A8fIE9UEJmpoEDMSVBN8HhN3dWcgIA="}, {"time": 1798618440000, "commit": "tYNMxewjPQB9aLW7OZysOglHR8hacl5BztO/FK3kgSQ=", "sig": "MEQCID/MlrUO+4wRsVsYQyrti1I29xXV5um2z0sgOe4VRKiUAiBqYa7tPEJtfx5u4zdo6a94HE71qG/jYQ99Pi09yhNGng=="}], "opened": {"1": {"salt": "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=", "data": "eyJraW5kIjogImJhbmsiLCAiZW52aXJvbm1lbnQiOiAicHJhY3RpY2UiLCAiY291bnRyeSI6ICJHQiIsICJiYW5rIjogIlRlc3QgYmFuayIsICJzb3VyY2UiOiAiUHJhY3RpY2UgYmFuayIsICJob2xkZXIiOiAiIiwgIm51bWJlciI6ICIiLCAiYWNjb3VudCI6ICJzYW1wbGUiLCAiY3VycmVuY3kiOiAiR0JQIiwgImFtb3VudCI6ICIxMjA0LjE2IiwgInJlcGx5IjogIjAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAiLCAic2lnbmVkIjogZmFsc2V9"}}}""".toByteArray())
        val log=file.list("entries").map { Sealed(it.integer("time"),it.text("commit").bytes64(),it.text("sig").bytes64()) }
        val shown=file.required("opened").required("1")
        assertEquals(2,log.size)
        Seal.verify(file.text("key").bytes64(),log)
        assertArrayEquals(log[1].commit,Seal.commit(Opening(shown.text("salt").bytes64(),shown.text("data").bytes64())))
        rejected(log.reversed(),file.text("key").bytes64())
    }

    // test_verify_seal.py reads this same text, so the verifier and the app agree on what a fetched balance says.
    private val starling=Reply("""{"clearedBalance":{"currency":"GBP","minorUnits":120416}}""".toByteArray())
    private val fetched=Seal.fetched(Bank.STARLING,Reading("0a1b2c3d-0000-4000-8000-00000000abcd",120416),starling)

    @Test fun aFetchedBalanceNamesItsBankAndReply() {
        assertEquals("""{"kind":"bank","environment":"sandbox","country":"GB","bank":"Starling Bank","source":"Starling","holder":"","number":"",""" +
            """"account":"0a1b2c3d-0000-4000-8000-00000000abcd","currency":"GBP","amount":"1204.16",""" +
            """"reply":"0ff97c6afbb3838fa4bbef74e07276cec970de5c691e56c9c5e8cdcc93abad9c","signed":false}""",String(fetched))
        // bunq's reply names the holder and the IBAN, so the seal carries both.
        val bunq=parse(Seal.fetched(Bank.BUNQ,Reading("42",1,holder="Test Person",number="NL00BUNQ0000000000"),Reply(byteArrayOf(1),"c2ln")))
        assertEquals(listOf("NL","Test Person","NL00BUNQ0000000000"),listOf("country","holder","number").map(bunq::text))
        assertEquals("US",parse(Seal.fetched(Bank.SIMPLEFIN,Reading("a",1),Reply(byteArrayOf(1)))).text("country"))
        val plaid=parse(Seal.fetched(Bank.PLAID,Reading("GBP-a1",11000,currency="GBP"),Reply(byteArrayOf(1))))
        assertEquals(listOf("Flexible Platypus Open Banking","Plaid"),listOf(plaid.text("bank"),plaid.text("source")))
        assertEquals("practice",parse(Seal.fetched(Bank.DEMO,Reading("sample",1),Reply(byteArrayOf(1)))).text("environment"))
        assertEquals("EUR",parse(Seal.fetched(Bank.BUNQ,Reading("42",1),Reply(byteArrayOf(1),"c2ln"))).text("currency"))
        assertEquals(true,parse(Seal.fetched(Bank.BUNQ,Reading("42",1),Reply(byteArrayOf(1),"c2ln"))).required("signed").booleanValue())
    }

    @Test fun thePhoneKeepsOpeningsOnlyForReadingsItKeeps() {
        val other=Seal.fetched(Bank.STARLING,Reading("0a1b2c3d-0000-4000-8000-00000000abcd",999),starling)
        var log=SealLog(key,emptyList()).add("a",t0,fetched,::sign).add("b",t0+1,other,::sign).add("a",t0+day,other,::sign)
        log=SealLog.decode(parse(json.writeValueAsBytes(log.encode())))
        Seal.verify(log.key,log.chain)
        assertEquals(true,log.holds("a",t0,fetched))
        assertFalse(log.holds("a",t0,other))
        assertFalse(log.holds("b",t0,fetched))
        val shown=parse(log.export("a",t0))
        System.getenv("SEAL_BANK_SAMPLE")?.let { java.io.File(it).writeBytes(log.export("a",t0)) }
        assertEquals(3,shown.list("entries").size)
        assertEquals(listOf("0"),shown.required("opened").fieldNames().asSequence().toList())
        // Forgetting a reading keeps its place in the chain and drops what it said.
        val less=SealLog.decode(parse(json.writeValueAsBytes(log.forget { it.owner=="a" && it.entry.time==t0 }.encode())))
        assertArrayEquals(Seal.verify(log.key,log.chain),Seal.verify(less.key,less.chain))
        assertFalse(less.holds("a",t0,fetched))
        assertThrows(Exception::class.java) { less.export("a",t0) }
        assertEquals(true,less.holds("a",t0+day,other))
        assertEquals(4,less.add("a",t0+2*day,fetched,::sign).chain.size)
    }

    @Test fun exportForThePythonVerifier() {
        val out=Seal.export(key,chain,mapOf(1 to openings[1],2 to openings[2]))
        assertEquals(3,parse(out).list("entries").size)
        System.getenv("SEAL_SAMPLE")?.let { java.io.File(it).writeBytes(out) }
    }
}
