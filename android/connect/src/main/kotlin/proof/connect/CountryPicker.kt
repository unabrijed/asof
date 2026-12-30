package proof.connect

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Currency
import java.util.Locale

// A white row that opens a searchable list. The country and currency rows share it.
@Composable
private fun PickRow(label:String,value:String,lead:String,enabled:Boolean,empty:Boolean,open:()->Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White)
        .clickable(enabled=enabled,role=Role.Button,onClick=open).padding(16.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        if(lead.isNotEmpty()) Text(lead,fontSize=27.sp)
        Column(Modifier.weight(1f)) {
            Text(label,style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
            Text(value,fontSize=18.sp,fontWeight=FontWeight.Medium)
        }
        Text(if(empty) "Select" else "Change",style=MaterialTheme.typography.labelLarge,color=colors.primary)
    }
}

@Composable
private fun <T:Any> PickDialog(title:String,hint:String,none:String,selected:T?,id:(T)->String,find:(String)->List<T>,
                               close:()->Unit,pick:(T)->Unit,row:@Composable RowScope.(T)->Unit) {
    var query by remember { mutableStateOf("") }
    val results = remember(query) { find(query) }
    val colors = MaterialTheme.colorScheme
    AlertDialog(onDismissRequest=close,containerColor=Color.White,
        title={ Text(title) },
        text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,
                    label={Text(hint)},shape=RoundedCornerShape(12.dp))
                if(results.isEmpty()) Text(none)
                key(query) {
                    LazyColumn(Modifier.heightIn(max=370.dp)) {
                        items(results,key=id) { item ->
                            val current = selected == item
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(if(current) colors.secondaryContainer else Color.Transparent)
                                .clickable(role=Role.Button) { close(); pick(item) }
                                .heightIn(min=52.dp).padding(horizontal=10.dp,vertical=8.dp),
                                verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                row(item)
                                if(current) Text("✓",color=colors.primary)
                            }
                        }
                    }
                }
            }
        },confirmButton={TextButton(close) { Text("Cancel") }})
}

@Composable
internal fun CountryPicker(label:String,selected:String,enabled:Boolean,onPick:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    PickRow(label,if(selected.isEmpty()) "Choose country" else country(selected),
        if(selected.isEmpty()) "" else flag(selected),enabled,selected.isEmpty()) { open=true }
    if(open) PickDialog("All countries","Search country or code","No countries found.",selected,{ it },
        ::matchingCountries,{ open=false },onPick) { code ->
        Text(flag(code),fontSize=22.sp)
        Text(country(code),Modifier.weight(1f),color=MaterialTheme.colorScheme.primary,fontSize=16.sp)
    }
}

// Every currency a country uses. The country's own comes first, then USD, EUR and GBP.
@Composable
internal fun CurrencyPicker(region:String,selected:Currency,enabled:Boolean,onPick:(Currency)->Unit) {
    var open by remember { mutableStateOf(false) }
    PickRow("Currency",selected.currencyCode+"  ·  "+selected.getDisplayName(Locale.ENGLISH),"",enabled,false) { open=true }
    if(open) PickDialog("All currencies","Search currency or code","No currencies found.",selected,{ it.currencyCode },
        { matchingCurrencies(region,it) },{ open=false },onPick) { currency ->
        Text(currency.currencyCode,fontSize=16.sp,fontWeight=FontWeight.Medium)
        Text(currency.getDisplayName(Locale.ENGLISH),Modifier.weight(1f),color=MaterialTheme.colorScheme.primary,fontSize=16.sp)
    }
}
