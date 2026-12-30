package proof.connect

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Currency

class SealTest {
    private val pair=KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val key=pair.public.encoded
    private fun sign(bytes:ByteArray)=Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(bytes); sign() }
    private fun opening(i:Int,amount:Long)=Opening(ByteArray(32) { i.toByte() },Seal.manual("Test bank",Currency.getInstance("GBP"),amount))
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
        assertEquals("""{"kind":"manual","bank":"Test bank","currency":"GBP","amount":"1204.16"}""",String(openings[2].data))
    }

    // Written by test_verify_seal.py with openssl, so both implementations must agree.
    @Test fun verifiesALogWrittenByThePythonImplementation() {
        val file=parse("""{"format": "asof-seal/1", "key": "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEqVySAREp0eKuNPjXpS7utHuYCuv5aaxa//aUpC3O2Ejtoj9aIszSZMkMCFNlwiPCpNz4Kk514dxjT+GlTwgsug==", "entries": [{"time": 1798532040000, "commit": "SWGhvNLF/v4t7+cQglwq7Otr0FnYm2h2RkxuEZaRu6w=", "sig": "MEUCIDCKx86hHe88d0EBWr3TEbZquWqV/YTvNCIIwzkgNl33AiEA7RYdji9CuDTW131mj/4YxRbJQG4yMb2G/ibkMV19xFY="}, {"time": 1798618440000, "commit": "k/A0aydxuO43XOcF14I+pEiyfg3bw4Sn3IG0pmPLzzE=", "sig": "MEUCIAgF8/WoelifgC8X9//dkgdiYme7eZMqhfN5lGvYCyVJAiEA6v8U2Az3zcGv0yd8J4i+mR9zTL0TUlpMuGRpTFlUOvg="}], "opened": {"1": {"salt": "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=", "data": "eyJraW5kIjogIm1hbnVhbCIsICJiYW5rIjogIlRlc3QgYmFuayIsICJjdXJyZW5jeSI6ICJHQlAiLCAiYW1vdW50IjogIjEyMDQuMTYifQ=="}}}""".toByteArray())
        val log=file.list("entries").map { Sealed(it.integer("time"),it.text("commit").bytes64(),it.text("sig").bytes64()) }
        val shown=file.required("opened").required("1")
        assertEquals(2,log.size)
        Seal.verify(file.text("key").bytes64(),log)
        assertArrayEquals(log[1].commit,Seal.commit(Opening(shown.text("salt").bytes64(),shown.text("data").bytes64())))
        rejected(log.reversed(),file.text("key").bytes64())
    }

    @Test fun exportForThePythonVerifier() {
        val out=Seal.export(key,chain,mapOf(1 to openings[1],2 to openings[2]))
        assertEquals(3,parse(out).list("entries").size)
        System.getenv("SEAL_SAMPLE")?.let { java.io.File(it).writeBytes(out) }
    }
}
