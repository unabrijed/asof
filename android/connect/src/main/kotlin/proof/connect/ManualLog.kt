package proof.connect

import java.math.BigDecimal
import java.util.Currency

internal class BankDetails(val region:String,val name:String,val code:String,val ending:String) {
    init {
        require(region in countries && name.isNotBlank() && name.length <= 80)
        require(code == cleanCode(code) && codeIssue(region,code,name) == null)
        require(ending.isEmpty() || ending.matches(Regex("[0-9]{4}")))
    }
    val title get() = name + if(ending.isEmpty()) "" else "  ·  ••$ending"
}

internal class ManualEntry(val time:Long,val minor:Long)

internal class ManualLog(val id:String,val details:BankDetails,val currency:Currency,
                         val entries:List<ManualEntry>) {
    fun record(entry:ManualEntry) = ManualLog(id,details,currency,
        (listOf(entry) + entries).distinctBy { day(it.time) }.sortedByDescending { it.time }.take(30))

    fun encode():Map<String,Any> = mapOf(
        "country" to details.region, "name" to details.name, "code" to details.code,
        "ending" to details.ending, "currency" to currency.currencyCode,
        "entries" to entries.map { mapOf("time" to it.time,"minor" to it.minor) }
    )

    companion object {
        fun decode(id:String,node:com.fasterxml.jackson.databind.JsonNode) = ManualLog(id,
            BankDetails(node.text("country"),node.text("name"),node.text("code"),node.text("ending")),
            Currency.getInstance(node.text("currency")),
            node.list("entries").map { ManualEntry(it.integer("time"),it.integer("minor")) })
    }
}

internal fun Currency.amount(minor:Long) = BigDecimal.valueOf(minor,defaultFractionDigits).toPlainString()

// Format only for display. The editor takes ungrouped text and storage uses integer minor units.
internal fun Currency.displayAmount(minor:Long,locale:java.util.Locale=java.util.Locale.getDefault()):String {
    val scale=defaultFractionDigits
    return java.text.NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits=scale
        maximumFractionDigits=scale
    }.format(BigDecimal.valueOf(minor,scale))
}

internal fun Currency.parseAmount(raw:String):Long? {
    val value = raw.trim()
    if(!Regex("-?[0-9]+([.,][0-9]+)?").matches(value)) return null
    val number = BigDecimal(value.replace(',','.'))
    if(number.scale() > defaultFractionDigits) return null
    return runCatching { number.movePointRight(defaultFractionDigits).longValueExact() }.getOrNull()
}

// How old the last saved balance is on the phone's calendar, and what to do about it. Entry.saved in Journal.swift matches.
internal fun savedWhen(time:Long,now:Long=System.currentTimeMillis(),zone:java.time.ZoneId=java.time.ZoneId.systemDefault()):String {
    fun date(at:Long)=java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toEpochDay()
    val days=date(now)-date(time)
    return if(days<=0) "Saved today" else (if(days==1L) "Saved yesterday" else "Saved $days days ago")+". Add today’s balance."
}

internal val ManualEntry.utcDay:Long get() = Math.floorDiv(time,86_400_000L)

// Entries are newest first. Anchor the chart to the last saved day, even during an outage.
internal fun List<ManualEntry>.inWindow(days:Int):List<ManualEntry> {
    val latest=firstOrNull()?.utcDay ?: return emptyList()
    return takeWhile { latest-it.utcDay < days }
}
