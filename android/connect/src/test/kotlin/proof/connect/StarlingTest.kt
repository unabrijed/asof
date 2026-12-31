package proof.connect

import org.junit.Assert.*
import org.junit.Test

class StarlingTest {
    private val id="11a2029a-71db-4f7e-96bd-ff9af76162d0"
    private val number="00123456"
    private val link=Connection(Bank.STARLING,"testonly",identifiers=true)
    private val paths=mutableListOf<String>()
    private var named=true
    private val fields="""{"identifierType":"SORT_CODE","accountIdentifier":"$number","bankIdentifier":"001122"}"""
    private val banks=Banks(Transport { bank,path,_,payload ->
        assertNull(payload)
        assertEquals(Bank.STARLING,bank)
        paths.add(path)
        Reply(when(path) {
            "/api/v2/accounts" -> """{"accounts":[{"currency":"GBP","accountUid":"$id"},{"currency":"EUR","accountUid":"foreign"}]}"""
            "/api/v2/accounts/$id/identifiers" -> """{"accountIdentifiers":[{"identifierType":"IBAN"},$fields]}"""
            "/api/v2/accounts/$id/balance" -> """{"clearedBalance":{"minorUnits":750,"currency":"GBP"}}"""
            "/api/v2/account-holder/name" -> if(named) """{"accountHolderName":" Sample Holder "}""" else error("Denied")
            else -> error("Unexpected path")
        }.toByteArray())
    })
    @Test fun numberRequiresConsentAndStaysLocal() {
        val request=StarlingRequest(number,true)
        assertEquals(mapOf("challenge" to "example","flow" to "android-v1","identifiers" to "yes"),request.startParams("example"))
        assertFalse(StarlingRequest(number,false).valid)
        assertFalse(StarlingRequest("1234567",true).valid)
        assertThrows(Problem::class.java) { banks.starlingAccounts(Connection(Bank.STARLING,"testonly"),request) }
        assertTrue(paths.isEmpty())
        val selected=banks.starlingAccounts(link,request).single()
        assertEquals(id,selected.account)
        assertTrue(selected.identifiers)
        val details=banks.starlingDetails(selected)!!
        assertEquals(number,details.number)
        assertEquals("00-11-22",details.sortCode)
        assertThrows(Problem::class.java) { banks.starlingAccounts(link,StarlingRequest("00000000",true)) }
        assertTrue(paths.none { it.contains(number) })
    }
    @Test fun fetchReadsHolderAndNumberOnlyWithConsent() {
        val plain=Connection(Bank.STARLING,"testonly",account=id)
        val bare=inspect(plain,banks.fetch(plain).reply)
        assertEquals("",bare.holder+bare.number)
        assertEquals(listOf("/api/v2/accounts/$id/balance"),paths)
        val selected=link.select(id)
        val reply=banks.fetch(selected).reply
        val reading=inspect(selected,reply)
        assertEquals(750,reading.minor)
        assertEquals("Sample Holder",reading.holder)
        assertEquals("00-11-22 $number",reading.number)
        assertTrue(String(Seal.fetched(Bank.STARLING,reading,reply)).contains(""""holder":"Sample Holder","number":"00-11-22 $number""""))
        // A refused name still leaves the balance and the number.
        named=false
        val unnamed=inspect(selected,banks.fetch(selected).reply)
        assertEquals("" to "00-11-22 $number",unnamed.holder to unnamed.number)
    }
    @Test fun idMatchingDoesNotReadNumbers() {
        val request=StarlingRequest(id,false)
        assertFalse(request.startParams("example").containsKey("identifiers"))
        val selected=banks.starlingAccounts(Connection(Bank.STARLING,"testonly"),request).single()
        assertEquals(id,selected.account)
        assertThrows(IllegalArgumentException::class.java) { banks.starlingDetails(selected) }
        assertEquals(listOf("/api/v2/accounts"),paths)
    }
    @Test fun legacyAndAmbiguousDetails() {
        fun read(json:String)=ukDetails(Reply(json.toByteArray()))
        assertEquals(number,read(fields)?.number)
        assertNull(read(fields.replace(number,"1234")))
        assertNull(read("""{"accountIdentifiers":[$fields,$fields]}"""))
        assertNull(read("""{"accountIdentifiers":[{"identifierType":"IBAN"}]}"""))
    }
    @Test fun logoCoverage() {
        val entries=countries.flatMap { region->bankChoices(region).map { region to it } }
        assertTrue(entries.count { (region,name)->bankLogo(region,name)!=null }>=326)
        assertNotNull(bankLogo("GB",STARLING_BANK))
        assertNotNull(bankLogo("IN","State Bank of India"))
        assertNull(bankLogo("GB","Unknown"))
    }
}
