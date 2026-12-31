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
            BankDetails(code,"Example Bank","","")
            assertEquals(bankChoices(code).distinct(),bankChoices(code))
        }
    }

    @Test fun searchReachesOtherCountries() {
        fun found(region:String,query:String) = searchBanks(region,query,false).map { it.region+"/"+it.name }
        assertEquals(bankChoices("IN"),searchBanks("IN","",false).map { it.name })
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
        fun codes(region:String,query:String="") = matchingCurrencies(region,query).map { it.currencyCode }
        assertEquals(listOf("INR","USD","EUR","GBP","AED"),codes("IN").take(5))
        assertEquals(listOf("GBP","USD","EUR","AED"),codes("GB").take(4))
        assertEquals(listOf("USD","EUR","GBP","AED"),codes("AQ").take(4))
        assertEquals(codes("IN").distinct(),codes("IN"))
        assertTrue(listOf("JPY","CHF","SGD","AED","KWD").all { it in codes("IN") })
        assertEquals(listOf("JPY"),codes("IN","yen"))
        assertEquals("CHF",codes("IN"," chf ").single())
        assertTrue(codes("IN","zzzz").isEmpty())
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

    @Test fun codesAndSuffix() {
        fun valid(region:String,raw:String,pick:String="") = codeIssue(region,cleanCode(raw),pick)==null
        assertTrue(valid("IN","hdfc 0abc123","HDFC Bank"))
        assertFalse(valid("IN","SBIN0123456","HDFC Bank"))
        assertFalse(valid("IN","HDFC1123456"))
        assertFalse(valid("IN","HDFC012345"))
        assertTrue(valid("IN","ABCD0ABC123"))
        assertTrue(valid("GB","00-11-22"))
        assertTrue(valid("AU","012-345"))
        assertTrue(valid("CA","12345-678"))
        assertTrue(valid("US","012345678"))
        assertFalse(valid("US","01234567"))
        assertTrue(valid("DE","abcddeff"))
        assertTrue(valid("DE","abcddeff123"))
        assertFalse(valid("FR","ABCDDEFF"))
        assertTrue(runCatching { BankDetails("IN","Example Bank","","12345") }.isFailure)
        assertTrue(runCatching { BankDetails("GB","Example Bank","ABCDEF","") }.isFailure)
    }

    @Test fun manualRoundTrip() {
        val inr=currencyFor("IN")!!
        assertEquals(1234L,inr.parseAmount("12.34"))
        assertEquals("-12.34",inr.amount(-1234))
        assertNull(inr.parseAmount("1.234"))
        assertNull(inr.parseAmount("9".repeat(21)))
        assertNull(currencyFor("JP")!!.parseAmount("10.5"))
        val bank=BankDetails("IN","HDFC Bank","HDFC0ABC123","0042")
        var log=ManualLog("manual/test",bank,inr,emptyList())
        for(i in 1..32) log=log.record(ManualEntry(i*86400000L,i.toLong()))
        log=log.record(ManualEntry(32*86400000L+10,77))
        val restored=ManualLog.decode(log.id,parse(json.writeValueAsBytes(log.encode())))
        assertEquals(30,restored.entries.size)
        assertEquals(77L,restored.entries.first().minor)
        assertEquals(3L,restored.entries.last().minor)
        assertEquals("HDFC0ABC123",restored.details.code)
        assertEquals("0042",restored.details.ending)
    }
}
