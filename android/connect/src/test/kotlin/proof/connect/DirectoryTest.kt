package proof.connect

import java.util.Locale
import org.junit.Test
import org.junit.Assert.*

class DirectoryTest {
    @Test fun regionsAndFlags() {
        assertEquals(Locale.getISOCountries().toSet(),matchingCountries("").toSet())
        assertEquals(countries.size,countries.map(::flag).distinct().size)
        assertTrue(countries.all { country(it).isNotBlank() })
        assertEquals("IN",defaultRegion(listOf(Locale.ENGLISH,Locale.forLanguageTag("hi-IN"))))
        assertEquals("",defaultRegion(listOf(Locale.ENGLISH)))
        assertEquals("🇮🇳",flag("IN"))
        assertEquals(listOf("IN"),matchingCountries("🇮🇳"))
        assertEquals("IN",matchingCountries("in").first())
        assertEquals("GB",matchingCountries(" UK ").first())
        assertEquals("US",matchingCountries("United States").first())
        assertTrue(matchingCountries("Atlantis").isEmpty())
    }

    @Test fun localSuggestionsAndFallback() {
        assertEquals("State Bank of India",bankChoices("IN","sbi").single())
        assertEquals("Axis Bank",bankChoices("IN","utib").single())
        assertEquals("HDFC Bank",bankChoices("IN","hdfc 0abc123").single())
        assertEquals("",searchIfsc("US","HDFC0ABC123"))
        assertTrue(bankChoices("IN","ABCD0ABC123").isEmpty())
        assertTrue("HDFC Bank" in bankChoices("IN"))
        assertFalse("HDFC Bank" in bankChoices("GB"))
        assertTrue("Barclays" in bankChoices("GB"))
        assertTrue(bankChoices("AQ").isEmpty())
        for(code in countries) {
            assertEquals(bankChoices(code).distinct(),bankChoices(code))
        }
    }

    @Test fun searchReachesOtherCountries() {
        fun found(region:String,query:String) = searchBanks(region,query).map { it.region+"/"+it.name }
        assertEquals(bankChoices("IN"),searchBanks("IN","").map { it.name })
        assertTrue(found("IN","h").all { it.startsWith("IN/") })
        assertEquals("IN/HDFC Bank",found("IN","hdfc").first())
        val hsbc=found("IN","hsbc")
        assertTrue(listOf("GB/HSBC UK","HK/HSBC","MX/HSBC","MT/HSBC Malta").all { it in hsbc })
        assertEquals(hsbc.distinct(),hsbc)
        assertEquals("TR/Garanti BBVA",found("IN","bbva").last())
        assertEquals(listOf("IN/HDFC Bank"),found("GB","hdfc0abc123"))
        assertEquals(listOf("MA/Bank of Africa","US/Bank of America"),found("GB","boa"))
        assertEquals("FR/Crédit Agricole",found("GB","credit agricole").single())
        assertEquals("GB/Starling Bank",found("AQ","starl").single())
        assertTrue(found("IN","zzzz").isEmpty())
    }

    // The iPhone app ships the same directory. Skipped where this module sits without the iPhone sources.
    @Test fun iPhoneDirectoryMatches() {
        val ios=java.io.File("../../ios/AsOf")
        org.junit.Assume.assumeTrue(ios.isDirectory)
        val listed=parse(java.io.File(ios,"Banks.json").readBytes())
        val regions=listed.fieldNames().asSequence().toList()
        assertEquals(countries.filter { bankChoices(it).isNotEmpty() }.toSet(),regions.toSet())
        for(region in regions) assertEquals(region,bankChoices(region),listed.list(region).map { it.textValue() })
        val prefixes=Regex("\"([A-Z]{4})\": \"([^\"]+)\"").findAll(java.io.File(ios,"Journal.swift").readText())
            .associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals(indianBanks,prefixes)
        // Every Android bank icon has an iPhone asset under the name the iPhone app looks up. ios/bank-icons.py writes them.
        val assets=java.io.File(ios,"Assets.xcassets").list()!!.toSet()
        val missing=regions.flatMap { region -> bankChoices(region).filter { bankLogo(region,it)!=null }
            .map { "bank_"+region.lowercase()+"_"+it.foldName().filter { c -> c.code<128 }+".imageset" } }.filterNot(assets::contains)
        assertEquals(emptyList<String>(),missing)
    }

    @Test fun onlyConnectedBanksOpen() {
        assertEquals(Bank.STARLING,sandboxFor("GB",STARLING_BANK))
        assertEquals(Bank.BUNQ,sandboxFor("NL","bunq"))
        assertEquals(Bank.FINVERSE,sandboxFor("SG",FINVERSE_BANK))
        assertNull(sandboxFor("GB",FINVERSE_BANK))
        assertNull(sandboxFor("GB","Barclays"))
        assertNull(sandboxFor("US","Chase"))
        // Each test connection a listed bank opens is one that country offers.
        for(region in countries) for(name in directoryBanks(region,""))
            sandboxFor(region,name)?.let { assertTrue("$region/$name",it in localProviders(region)) }
    }
}
