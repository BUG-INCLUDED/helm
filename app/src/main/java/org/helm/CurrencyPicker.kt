package org.helm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Currency
import java.util.Locale

internal data class CurrencyOption(val code: String, val name: String, val regions: List<String>)

internal fun currencyOptions(locale: Locale): List<CurrencyOption> =
    Locale.getISOCountries().mapNotNull { region ->
        val code = currencyForRegion(region) ?: return@mapNotNull null
        val place = Locale.Builder().setRegion(region).build()
        code to listOf(region, place.getDisplayCountry(locale), place.getDisplayCountry(Locale.ENGLISH))
    }.groupBy({ it.first }, { it.second }).map { (code, places) ->
        CurrencyOption(code, Currency.getInstance(code).getDisplayName(locale), places.flatten().distinct())
    }.sortedBy { it.code }

@Composable
internal fun CurrencyPicker(code: String, label: String = "Currency", select: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Entry(label, "$code  ›") { open = true }
    if (!open) return
    val locale = LocalLocale.current.platformLocale
    val suggested = remember(locale) { currencyForRegion(locale.country) }
    var query by rememberSaveable { mutableStateOf("") }
    val all by produceState<List<CurrencyOption>?>(null, locale) {
        value = withContext(Dispatchers.Default) { currencyOptions(locale) }
    }
    val matches = remember(all, query, code, suggested) {
        val q = query.trim()
        all.orEmpty().filter { item ->
            item.code.contains(q, true) || item.name.contains(q, true) || item.regions.any { it.contains(q, true) }
        }.sortedBy { item ->
            when {
                q.isNotEmpty() && (item.code.equals(q,true) || item.regions.any { it.equals(q,true) }) -> 0
                item.code == suggested -> 1
                item.code == code -> 2
                else -> 3
            }
        }
    }
    AlertDialog(onDismissRequest = { open = false }, title = { Text(label) }, text = {
        Column {
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Country or currency") },
                modifier = Modifier.fillMaxWidth())
            if (all == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (matches.isEmpty()) Note("No matches. Try a currency code like USD.")
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(matches, key = { it.code }) { item ->
                    val hint = when {
                        item.code == suggested && query.isBlank() -> locale.getDisplayCountry(locale)
                        query.isNotBlank() -> item.regions.firstOrNull { it.length > 2 && it.contains(query.trim(), true) }
                        else -> null
                    }
                    Row(Modifier.fillMaxWidth().heightIn(min=56.dp)
                        .selectable(item.code == code, role = Role.RadioButton) {
                            open = false
                            if (code != item.code) select(item.code)
                        }.padding(vertical=8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end=8.dp)) {
                            Text(item.code + " · " + item.name, style=MaterialTheme.typography.bodyLarge)
                            if(hint!=null) Caption(hint)
                        }
                        RadioButton(selected = item.code == code, onClick = null)
                    }
                }
            }
        }
    }, confirmButton = { TextButton({ open = false }) { Text("Cancel") } })
}
