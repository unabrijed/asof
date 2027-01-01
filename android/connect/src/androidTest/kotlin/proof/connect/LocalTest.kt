package proof.connect

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import android.os.Build

class LocalTest {
    @Test fun starlingReapprovalKeepsHistoryAndSelection() {
        if(InstrumentationRegistry.getArguments().getString("newTrial")!="yes") return
        check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.startsWith("google/sdk"))
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val local=Local(ctx)
        check(!local.exists())
        val id="11a2029a-71db-4f7e-96bd-ff9af76162d0"
        val link=Connection(Bank.STARLING,"original",account=id,expires=Long.MAX_VALUE)
        val approved=Connection(Bank.STARLING,"updated-test",account=id,expires=Long.MAX_VALUE,identifiers=true)
        val banks=Banks(Transport { _,path,headers,_ ->
            Reply(when(path) {
                "/api/v2/accounts/$id/balance" -> """{"clearedBalance":{"minorUnits":750,"currency":"GBP"},"effectiveBalance":{"minorUnits":100,"currency":"GBP"}}"""
                "/api/v2/accounts/$id/identifiers" -> {
                    assertEquals("Bearer updated-test",headers["Authorization"])
                    """{"accountIdentifier":"00123456","bankIdentifier":"001122"}"""
                }
                "/api/v2/account-holder/name" -> """{"accountHolderName":"Sample Holder"}"""
                else -> error("Unexpected path")
            }.toByteArray())
        })
        try {
            local.profile("SampleUser","GB")
            local.connect(link,false,banks)
            assertTrue(runCatching { local.starlingDetails(id,banks) }.isFailure)
            assertTrue(runCatching { local.upgradeStarling(approved.select("different")) }.isFailure)
            local.upgradeStarling(approved)
            val restored=Local(ctx)
            val summary=restored.dashboard().summaries.single()
            assertEquals("7.50",summary.rows.single().reading.amount())
            assertTrue(summary.identifiers)
            assertFalse(summary.active)
            val before=ctx.getSharedPreferences("connect",0).all
            assertEquals("00123456",restored.starlingDetails(id,banks)?.number)
            assertEquals(before,ctx.getSharedPreferences("connect",0).all)
            // After approval the next balance is saved and sealed with the holder and number.
            val tomorrow=System.currentTimeMillis()+86400000
            restored.sync(Bank.STARLING,banks=banks,now={tomorrow})
            val row=Local(ctx).dashboard().summaries.single().rows.first()
            assertEquals("Sample Holder" to "00-11-22 00123456",row.reading.holder to row.reading.number)
            assertTrue(row.sealed)
            val opened=parse(restored.exportSeal(Bank.STARLING,row.time)).required("opened").single()
            assertTrue(String(opened.text("data").bytes64()).contains(""""holder":"Sample Holder","number":"00-11-22 00123456""""))
        } finally { local.erase() }
    }

    @Test fun sandboxHistoryWithFixtures() {
        if(InstrumentationRegistry.getArguments().getString("newTrial")!="yes") return
        check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.startsWith("google/sdk"))
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val local=Local(ctx)
        check(!local.exists())
        val banks=Banks(Transport { _,path,_,_ ->
            Reply(when(path) {
                "/data/v1/accounts" -> """{"results":[{"account_id":"demo-uk","currency":"GBP"}]}"""
                "/data/v1/accounts/demo-uk/balance" -> """{"results":[{"current":98.76,"currency":"GBP"}]}"""
                "/plaid/start" -> """{"account":"checking","currency":"GBP","minor":101,"token":"sample-secret"}"""
                "/plaid/balance" -> """{"account":"checking","currency":"GBP","minor":99}"""
                else -> error("Unexpected path")
            }.toByteArray())
        })
        try {
            local.profile("SampleUser","IN")
            val (link,first)=banks.plaidDemo()
            local.connect(link,true,first=first)
            val tl=banks.trueLayerAccounts(Connection(Bank.TRUELAYER,"mock-bearer",expires=Long.MAX_VALUE)).single()
            local.connect(tl,true,banks)
            val tomorrow=System.currentTimeMillis()+86400000
            for (bank in listOf(Bank.TRUELAYER,Bank.PLAID)) {
                Local(ctx).sync(bank,banks=banks,now={tomorrow})
            }
            val summaries=Local(ctx).dashboard().summaries.associateBy { it.bank }
            assertEquals(listOf("0.99","1.01"),summaries.getValue(Bank.PLAID).rows.map { it.reading.amount() })
            assertEquals(listOf("98.76","98.76"),summaries.getValue(Bank.TRUELAYER).rows.map { it.reading.amount() })
            val storage=ctx.getSharedPreferences("connect",0).all.values.joinToString()
            assertFalse(storage.contains("mock-bearer") || storage.contains("sample-secret"))
            // Finverse saves the chosen account, keeps no token and adds a day only after a new sign-in.
            fun read(minor:Long,time:Long)=finverseAccounts(parse("""{"accounts":[{"minor":$minor,"currency":"HKD","number":"111123456666","holder":""},
                {"minor":5,"currency":"HKD","number":"123456789","holder":""}]}""".toByteArray()),time)
            val (account,today)=read(1980658,tomorrow-86400000).first()
            local.connect(account,true,first=today)
            local.renew(Bank.FINVERSE,read(1980700,tomorrow))
            val finverse=local.dashboard().summaries.single { it.bank==Bank.FINVERSE }
            assertFalse(finverse.active)
            assertEquals(listOf("19807.00","19806.58"),finverse.rows.map { it.reading.amount() })
            assertTrue(finverse.rows.all { it.sealed })
            assertTrue(runCatching { local.renew(Bank.FINVERSE,read(1,tomorrow).drop(1)) }.exceptionOrNull() is Problem)
            local.disconnect(Bank.FINVERSE)
            local.disconnect(Bank.PLAID)
            assertEquals(Bank.TRUELAYER,local.dashboard().summaries.single().bank)
        } finally { local.erase() }
    }


    @Test fun simpleFinNextDay() {
        val args=InstrumentationRegistry.getArguments()
        if(args.getString("newTrial")!="yes" || args.getString("simpleFinOnline")!="yes") return
        check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.startsWith("google/sdk"))
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val local=Local(ctx)
        check(!local.exists())
        try {
            local.profile("SampleUser","IN")
            val link=SimpleFinDemo.connect(Https)
            local.connect(link,true)
            val first=local.dashboard().summaries.single().rows.single()
            val prefs=ctx.getSharedPreferences("connect",0)
            val raw=prefs.all.values.joinToString()
            assertFalse(raw.contains(link.token))
            assertFalse(raw.contains("Demo Checking"))
            val id=prefs.all.keys.single { "/" in it }.substringBefore("/")
            val tomorrow=first.time+86400000
            val restored=Local(ctx)
            restored.sync(Bank.SIMPLEFIN,id,now={tomorrow})
            restored.sync(Bank.SIMPLEFIN,id,now={tomorrow+1500})
            val log=restored.dashboard().summaries.single()
            assertFalse(log.lastIssue)
            assertEquals(2,log.rows.size)
            assertEquals(tomorrow,log.rows.first().time)
            assertEquals(SimpleFinDemo.account,log.rows.first().reading.account)
        } finally { local.erase() }
    }

    @Test fun storageAndDaily() {
        if(InstrumentationRegistry.getArguments().getString("newTrial")!="yes") return
        check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.startsWith("google/sdk"))
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val local=Local(ctx)
        check(!local.exists())
        val prefs=ctx.getSharedPreferences("connect",0)
        try {
            local.profile("NoPlaintextName","IN")
            val demo=Connection(Bank.DEMO,account="sample")
            local.connect(demo,true)
            val first=local.dashboard().summaries.single().rows.single()
            // The Keystore key signed it.
            assertTrue(first.sealed)
            assertEquals("Sample Holder",first.reading.holder)
            val id=prefs.all.keys.single { "/" in it }.substringBefore("/")
            val tomorrow=first.time+86400000
            local.sync(Bank.DEMO,id,now={tomorrow})
            local.sync(Bank.DEMO,id,now={tomorrow+1500})
            val list=Local(ctx).dashboard().summaries.single().rows
            assertEquals(2,list.size)
            assertEquals(tomorrow,list.first().time)
            assertFalse(prefs.all.values.joinToString().contains("NoPlaintextName"))
            local.daily(Bank.DEMO,false)
            local.sync(Bank.DEMO,id,now={tomorrow+86400000})
            assertEquals(2,local.dashboard().summaries.single().rows.size)
            val field=id+"/"+day(tomorrow)
            val blob=prefs.getString(field,null)!!
            prefs.edit().putString(field,(if(blob.startsWith("A")) "B" else "A")+blob.drop(1)).commit()
            assertTrue(runCatching { local.dashboard() }.isFailure)
            local.disconnect(Bank.DEMO)
            assertTrue(local.dashboard().summaries.isEmpty())
            val other=Connection(Bank.STARLING,"sampletoken",account="1f4219bb-0fa3-4d2c-8b17-0fff0c536866")
            assertTrue(runCatching { local.connect(other,true,Banks(Transport{_,_,_,_->throw Problem("Denied")})) }.isFailure)
            assertTrue(local.dashboard().summaries.isEmpty())
        } finally { local.erase() }
        assertFalse(local.exists())
    }
}
