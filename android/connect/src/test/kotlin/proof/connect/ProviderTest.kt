package proof.connect

import org.junit.Assert.*
import org.junit.Test

class ProviderTest {
    private fun response(data:String)=Reply(data.toByteArray())

    @Test fun mockBank() {
        var amount="120.36"
        val api=Banks(Transport { bank,path,headers,body ->
            assertNull(body)
            assertEquals(Bank.TRUELAYER,bank)
            assertEquals("Bearer fake-token",headers["Authorization"])
            when(path) {
                "/data/v1/accounts" -> response("""{"results":[{"currency":"GBP","account_id":"sample-01"},{"currency":"EUR","account_id":"other"}]}""")
                "/data/v1/accounts/sample-01/balance" -> response("""{"results":[{"currency":"GBP","current":$amount,"available":500}]}""")
                else -> error("unexpected")
            }
        })
        val link=api.trueLayerAccounts(Connection(Bank.TRUELAYER,"fake-token")).single()
        val obs=api.fetch(link)
        assertEquals("120.36",inspect(link,obs.reply).amount())
        assertTrue(runCatching { inspect(link.select("different"),obs.reply) }.isFailure)
        for (bad in listOf("0.001","null","true","\"2.5\"")) {
            amount=bad
            assertTrue(runCatching { api.fetch(link) }.isFailure)
        }
    }

    @Test fun finverse() {
        fun accounts(vararg rows:String)=finverseAccounts(parse("""{"accounts":[${rows.joinToString()}]}""".toByteArray()),9L)
        val savings="""{"minor":1980658,"currency":"HKD","number":"111123456666","holder":"Test Person"}"""
        val (link,obs)=accounts(savings,"""{"minor":-7,"currency":"SGD","number":"123456789","holder":""}""").first()
        assertEquals("HKD-111123456666",link.account)
        assertEquals("",link.token)
        val read=inspect(link,obs.reply)
        assertEquals(listOf("19806.58","HKD","Test Person","111123456666"),listOf(read.amount(),read.currency,read.holder,read.number))
        val sealed=parse(Seal.fetched(Bank.FINVERSE,read,obs.reply))
        assertEquals(listOf("sandbox","HK",FINVERSE_BANK,"Finverse"),listOf("environment","country","bank","source").map(sealed::text))
        assertTrue(runCatching { inspect(link.select("SGD-111123456666"),obs.reply) }.isFailure)
        for(bad in listOf(savings.replace("HKD","JPY"),savings.replace("1980658","1.5"),savings.replace("111123456666","1/2"))) {
            assertTrue(runCatching { accounts(bad) }.isFailure)
        }
        assertTrue(runCatching { accounts(savings,savings) }.isFailure)
        // Nothing can read it in the background.
        assertFalse(Bank.FINVERSE.daily)
        assertThrows(Problem::class.java) { Banks(Transport { _,_,_,_ -> error("Nothing may be sent") }).fetch(link) }
    }

    @Test fun plaid() {
        var unit="USD"
        val api=Banks(Transport { bank,path,_,body ->
            assertEquals(Bank.PLAID,bank)
            val payload=parse(body!!)
            if(path=="/plaid/start") {
                assertEquals("UK",payload.text("demo"))
                response("""{"account":"demo","currency":"USD","minor":457,"token":"opaque-handle"}""")
            } else {
                assertEquals("/plaid/balance",path)
                assertEquals("opaque-handle",payload.text("token"))
                response("""{"account":"demo","currency":"$unit","minor":-7}""")
            }
        })
        val (link,first)=api.plaidDemo()
        assertEquals("4.57",inspect(link,first.reply).amount())
        assertFalse(first.reply.bytes.decodeToString().contains("opaque-handle"))
        val read=inspect(link,api.fetch(link).reply)
        assertEquals("-0.07",read.amount())
        assertEquals("USD",read.currency)
        unit="GBP"
        assertTrue(runCatching { api.fetch(link) }.isFailure)
    }
}
