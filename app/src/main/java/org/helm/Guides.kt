package org.helm

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.*
import java.time.format.TextStyle

@Composable internal fun Choice(label:String,selected:String,options:List<String>,change:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Entry(label,selected) { open=true }
        DropdownMenu(open,{open=false}) {
            options.forEach { s -> DropdownMenuItem({Text(s)},{open=false;change(s)}) }
        }
    }
}

@Composable internal fun WeekdayPicker(mask:Int,change:(Int)->Unit) {
    var expand by rememberSaveable { mutableStateOf(false) }
    val locale=LocalLocale.current.platformLocale
    val days=DayOfWeek.values()
    fun bit(d:DayOfWeek)=1 shl (d.value-1)
    val label=if(mask==0) "Daily" else days.filter { bit(it) and mask!=0 }
        .joinToString { it.getDisplayName(TextStyle.SHORT,locale) }
    Entry("Repeat",label) { expand=!expand }
    if(expand) {
        days.forEach { day ->
            Toggle(day.getDisplayName(TextStyle.FULL,locale),mask and bit(day)!=0) { change(mask xor bit(day)) }
        }
        Note("Leave all days unchecked to repeat daily.")
    }
}

internal val goals=listOf("General fitness","Strength","Mobility","Endurance")
internal data class Session(val movements:List<String>,val rounds:String,val rest:String,val guidance:String)

internal fun session(goal:String) = when(goal) {
    "Strength" -> Session(listOf("Squat · 8 reps","Wall push-up · 8 reps","Glute bridge · 10 reps",
        "Bird dog · 6 per side"),"2 rounds","60–90 sec","When this feels easy, try one more rep per set.")
    "Mobility" -> Session(listOf("Shoulder rolls · 8 each way","Standing side bend · 5 per side",
        "Cat–cow · 6 slow reps","Ankle circles · 8 each way"),"2 rounds","30 sec","Stay within a comfortable range and breathe normally.")
    "Endurance" -> Session(listOf("Brisk walk · 2 min","Easy walk · 1 min"),
        "5 rounds","As needed","Choose a pace that lets you talk. Add a round if you feel comfortable.")
    else -> Session(listOf("March in place · 1 min","Squat · 8 reps","Wall push-up · 8 reps",
        "Standing calf raise · 10 reps","Bird dog · 5 per side"),
        "2 rounds","45–60 sec","Rest as long as you need. One round is fine.")
}

internal fun activitySession(kind:String?,goal:String):Session {
    val outdoor=when(kind) {
        "Walking" -> "Walk at a comfortable pace" to "Ease back to a stroll"
        "Running" -> "Jog at an easy pace" to "Walk to recover"
        "Cycling" -> "Pedal at an easy pace" to "Slow down to recover"
        "Swimming" -> "Swim one comfortable length" to "Rest at the wall"
        "Stretching" -> return session("Mobility")
        "Strength training" -> return session("Strength")
        else -> return session(goal)
    }
    val water=kind=="Swimming"
    return Session(listOf(outdoor.first+if(water) "" else " · 2 min",outdoor.second+" · 1 min"),
        if(goal=="Endurance") "5 rounds" else "3 rounds","As needed",
        "Take breaks or finish early if you need to.")
}

@Composable internal fun Workout(goal:String,kind:String?=null) {
    val plan=activitySession(kind,goal)
    Section("${kind?:goal} · ${plan.rounds}")
    Note("Start with a few minutes of easy movement.")
    plan.movements.forEachIndexed { i,s -> Text("${i+1}.  $s",Modifier.padding(vertical=5.dp)) }
    Note("Rest between movements · ${plan.rest}")
    Note(plan.guidance+" Stop if you feel pain or get dizzy.")
}

internal enum class MealCountry(val label:String,val currency:String) {
    MOROCCO("Morocco","MAD"), FRANCE("France","EUR"), UK("United Kingdom","GBP"), US("United States","USD")
}

internal enum class MealGoal(val label:String) {
    BALANCED("Balanced meals"), PROTEIN("More protein"), FIBRE("More fibre"), TRAINING("Fuel training")
}

internal enum class ActivityLevel(val label:String) {
    LIGHT("Light"), MODERATE("Moderate"), ACTIVE("Very active")
}

internal data class Meal(
    val name:String, val minutes:Int, val ingredients:Set<String>, val directions:String,
    val breakfast:Boolean, val costs:List<Int>, val familiarIn:Set<MealCountry>,
    val protein:Boolean, val fibre:Boolean, val hearty:Boolean, val groups:Int
) {
    fun cost(country:MealCountry) = costs[country.ordinal]
}

private val proteinFoods=setOf("milk","yogurt","egg","sardines","chicken","chickpeas","lentils","white beans")
private val fibreFoods=setOf("oats","chickpeas","lentils","white beans")
private val produce=setOf("banana","apple","tomato","orange","carrot","zucchini","lemon","cucumber","spinach","broccoli")
private val starches=setOf("oats","couscous","potato","rice","whole wheat bread")

private fun meal(name:String,time:Int,costs:List<Int>,ingredients:String,how:String,breakfast:Boolean=false,
                 vararg familiar:MealCountry):Meal {
    val foods=ingredients.split(", ").toSet()
    val protein=foods.any { it in proteinFoods }
    val fruitOrVegetable=foods.any { it in produce }
    val starch=foods.any { it in starches }
    val fibre=foods.any { it in fibreFoods } || "whole wheat bread" in foods
    val groups=listOf(protein,fruitOrVegetable,starch).count { it }
    return Meal(name,time,foods,how,breakfast,costs,familiar.toSet(),protein,fibre,protein && (starch || fibre),groups)
}

// Hand-entered planning estimates per serving, in MAD, EUR, GBP and USD respectively.
internal val meals=listOf(
    meal("Banana and oat bowl",8,listOf(8,1,1,2),"oats, milk, banana, cinnamon",
        "Simmer oats in milk until soft. Add sliced banana and a pinch of cinnamon.",true,MealCountry.UK,MealCountry.US),
    meal("Apple yogurt bowl",5,listOf(10,2,2,3),"yogurt, apple, oats, cinnamon",
        "Dice the apple. Layer it with plain yogurt, oats and cinnamon.",true,MealCountry.FRANCE,MealCountry.US),
    meal("Tomato and egg skillet",15,listOf(11,2,2,3),"egg, tomato, onion, cumin, olive oil",
        "Soften onion and tomato in olive oil with cumin. Add eggs and cook until the whites and yolks are firm.",true,MealCountry.MOROCCO),
    meal("Chickpeas with lemon",10,listOf(8,2,1,2),"chickpeas, lemon, cumin, olive oil, tomato",
        "Warm the cooked chickpeas. Mash lightly with olive oil and cumin, then add chopped tomato and lemon.",true,MealCountry.MOROCCO),
    meal("Orange and date oats",10,listOf(8,2,2,3),"oats, orange, dates, cinnamon",
        "Simmer oats in water with chopped dates and cinnamon. Top with orange segments.",true,MealCountry.MOROCCO,MealCountry.UK),
    meal("Lentils with carrots",35,listOf(10,2,2,3),"lentils, carrot, tomato, cumin, olive oil",
        "Simmer rinsed lentils and diced carrot in water until tender. Stir in grated tomato, cumin and olive oil. Simmer briefly.",false,MealCountry.MOROCCO,MealCountry.FRANCE),
    meal("Chickpea couscous",20,listOf(13,3,3,4),"couscous, chickpeas, zucchini, carrot, olive oil",
        "Steam the couscous as directed on the packet. Sauté the diced vegetables in olive oil until tender. Mix in the cooked chickpeas and couscous.",false,MealCountry.MOROCCO,MealCountry.FRANCE),
    meal("Sardine and potato salad",25,listOf(16,4,3,5),"sardines, potato, tomato, lemon, olive oil",
        "Boil cubed potato until tender. Drain and toss with plain canned sardines, tomato, olive oil and lemon.",false,MealCountry.MOROCCO,MealCountry.FRANCE),
    meal("Lemon chicken and rice",35,listOf(24,5,4,6),"chicken, rice, carrot, lemon, olive oil",
        "Cook the rice. Sauté diced chicken and carrot in olive oil until the chicken reaches 74 °C throughout. Serve over the rice with lemon.",false,MealCountry.UK,MealCountry.US),
    meal("White bean salad",10,listOf(11,3,2,3),"white beans, tomato, cucumber, parsley, lemon, olive oil",
        "Rinse cooked white beans. Toss with diced vegetables and parsley. Dress with olive oil and lemon.",false,MealCountry.FRANCE,MealCountry.US),
    meal("Rice and lentil bowl",30,listOf(12,2,2,3),"rice, lentils, onion, cumin, olive oil",
        "Cook rice and lentils separately in water until tender. Soften sliced onion in olive oil. Combine and season with cumin.",false,MealCountry.MOROCCO,MealCountry.US),
    meal("Spinach omelette",12,listOf(13,3,2,4),"egg, spinach, tomato, olive oil",
        "Wilt spinach in olive oil. Pour beaten eggs over it and cook through until firm. Serve with sliced tomato.",false,MealCountry.FRANCE,MealCountry.UK),

    meal("Chicken and broccoli rice bowl",30,listOf(25,5,4,6),"chicken, broccoli, rice, lemon, olive oil",
        "Cook the rice and steam the broccoli. Sauté the chicken in olive oil until it reaches 74 °C throughout. Serve together with lemon.",false,MealCountry.US,MealCountry.UK),
    meal("White beans on toast",12,listOf(13,3,2,4),"white beans, whole wheat bread, tomato, parsley, olive oil",
        "Warm cooked beans with tomatoes and olive oil. Spoon over toasted bread and add parsley.",true,MealCountry.UK),
    meal("Carrot and chickpea stew",30,listOf(12,3,2,3),"chickpeas, carrot, tomato, cumin, olive oil, lemon",
        "Simmer carrots in grated tomato until tender. Add cooked chickpeas, cumin, lemon and olive oil.",false,MealCountry.MOROCCO)
)
internal val allergens=mapOf("Milk" to setOf("milk","yogurt"),"Egg" to setOf("egg"),
    "Fish" to setOf("sardines"),"Wheat or gluten" to setOf("couscous","oats","whole wheat bread"),
    "Legumes" to setOf("chickpeas","lentils","white beans"))
private const val unlisted="Another or uncertain allergy"
private val diets=listOf("No restriction","Vegetarian","Vegan")
internal data class MealProfile(val diet:String=diets.first(),val avoid:Set<String> = emptySet(),
    val likes:Set<String> = emptySet(),val allergies:Set<String> = emptySet(),val budget:Int=0,val minutes:Int=0,
    val country:MealCountry=MealCountry.MOROCCO, val goal:MealGoal?=null,
    val heightCm:Int?=null, val weightKg:Int?=null, val activity:ActivityLevel?=null)

internal enum class Serving(val label:String) {
    STANDARD("Start with your usual portion and adjust to your appetite."),
    HEARTY("A larger portion may suit you if you’re hungry or training.")
}

internal fun MealProfile.serving():Serving {
    val largerBuild=(heightCm?:0) in 175..240 && (weightKg?:0) in 75..350
    val activeDay=activity==ActivityLevel.ACTIVE ||
        activity==ActivityLevel.MODERATE && (largerBuild || goal==MealGoal.TRAINING)
    return if(activeDay) Serving.HEARTY else Serving.STANDARD
}

private fun MealProfile.score(dish:Meal,breakfast:Boolean):Int {
    val goalFit=when(goal) {
        MealGoal.PROTEIN -> if(dish.protein) 4 else 0
        MealGoal.FIBRE -> if(dish.fibre) 4 else 0
        MealGoal.TRAINING -> if(dish.hearty) 3 else 0
        MealGoal.BALANCED, null -> 0
    }
    return (if(dish.breakfast==breakfast) 6 else 0)+dish.ingredients.count { it in likes }*2+
        (if(country in dish.familiarIn) 2 else 0)+(if(serving()==Serving.HEARTY && dish.hearty) 2 else 0)+
        dish.groups+goalFit
}

internal fun MealProfile.rank(breakfast:Boolean,day:Long):List<Meal> {
    if(diet !in diets || allergies.any { it !in allergens }) return emptyList()
    val blocked=avoid+allergies.flatMap { allergens.getValue(it) }+when(diet) {
        "Vegan" -> setOf("chicken","sardines","milk","yogurt","egg")
        "Vegetarian" -> setOf("chicken","sardines")
        else -> emptySet()
    }
    val options=meals.filter { dish ->
        dish.ingredients.none { it in blocked } && (budget==0 || dish.cost(country)<=budget) &&
            (minutes==0 || dish.minutes<=minutes)
    }
    if(options.isEmpty()) return emptyList()
    val offset=Math.floorMod(day,options.size.toLong()).toInt()
    return (options.drop(offset)+options.take(offset)).sortedByDescending { dish ->
        score(dish,breakfast)
    }
}

private inline fun <reified T:Enum<T>> SharedPreferences.enumValue(key:String):T? =
    enumValues<T>().find { it.name==getString(key,null) }

internal fun SharedPreferences.mealProfile():MealProfile {
    val country=enumValue<MealCountry>("meal.country")?:MealCountry.MOROCCO
    return MealProfile(
        getString("diet",diets.first())!!,getStringSet("avoid",emptySet())!!,getStringSet("likes",emptySet())!!,
        getStringSet("allergies",emptySet())!!,
        getInt("meal.budget.${country.name}",if(country==MealCountry.MOROCCO) getInt("budget",0) else 0),
        getInt("cook",0),country,enumValue<MealGoal>("meal.goal"),
        getInt("meal.height",0).takeIf { it in 120..240 },
        getInt("meal.weight",0).takeIf { it in 35..350 },enumValue<ActivityLevel>("meal.activity")
    )
}

@Composable private fun Measurement(label:String,value:Int?,limits:IntRange,unit:String,save:(Int?)->Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    Entry(label,value?.let { "$it $unit" }?:"Optional") {
        text=value?.toString().orEmpty()
        open=true
    }
    if(open) AlertDialog(
        onDismissRequest={open=false},title={Text(label)},
        text={Column {
            NumericField(text,unit) { text=it }
            if(value!=null) TextButton({save(null);open=false}) { Text("Clear") }
        }},
        confirmButton={TextButton({
            save(text.toIntOrNull())
            open=false
        },enabled=(text.toIntOrNull()?:0) in limits) { Text("Save") }},
        dismissButton={TextButton({open=false}) { Text("Cancel") }}
    )
}

@Composable internal fun MealPreferences() {
    val p=LocalContext.current.options()
    var profile by remember { mutableStateOf(p.mealProfile()) }
    var review by remember { mutableStateOf(p.getBoolean(REVIEW_ALLERGIES,false)) }
    DisposableEffect(p) {
        val changed=SharedPreferences.OnSharedPreferenceChangeListener { _,_ -> profile=p.mealProfile() }
        p.registerOnSharedPreferenceChangeListener(changed)
        onDispose { p.unregisterOnSharedPreferenceChangeListener(changed) }
    }
    var open by rememberSaveable { mutableStateOf("") }
    Note("Changes apply to all meal suggestions right away.")
    GroupTitle("Food")
    Choice("Diet",profile.diet,diets) { p.edit { putString("diet",it) } }
    val ingredients=remember { meals.flatMap { it.ingredients }.distinct().sorted() }
    @Composable fun options(name:String,key:String,values:List<String>,picked:Set<String>) {
        val summary=if(picked.isEmpty()) "Choose" else picked.joinToString { it.replaceFirstChar(Char::uppercase) }
        Entry(name,summary+"   ›") { open=key }
        if(open==key) AlertDialog(onDismissRequest={open=""},title={Text(name)},
            confirmButton={TextButton({open=""}) { Text("Done") }},
            text={ Column(Modifier.verticalScroll(rememberScrollState())) {
            values.forEach { item ->
                Toggle(item.replaceFirstChar { it.uppercase() },item in picked) { on ->
                    p.edit {
                        putStringSet(key,if(on) picked+item else picked-item)
                        if(on && key=="likes") putStringSet("avoid",profile.avoid-item)
                        if(on && key=="avoid") putStringSet("likes",profile.likes-item)
                    }
                }
            }
            } })
    }
    options("Allergies","allergies",allergens.keys.toList()+unlisted,profile.allergies)
    if(review) {
        Note("Your backup didn’t include allergy information. Check the list before resuming suggestions.")
        Primary("I’ve checked my allergies") {
            p.edit { remove(REVIEW_ALLERGIES) }
            review=false
        }
    }
    Note("Check labels and ask about cross-contact. If you’re unsure or your allergy isn’t listed, choose “Another or uncertain allergy” to pause suggestions.")
    options("Dislikes","avoid",ingredients,profile.avoid)
    options("Favourites","likes",ingredients,profile.likes)
    Section("Cooking")
    Choice("Country",profile.country.label,MealCountry.entries.map { it.label }) { label ->
        p.edit { putString("meal.country",MealCountry.entries.first { it.label==label }.name) }
    }
    NumberOption("Budget per serving",profile.budget,0..999," ${profile.country.currency}") {
        p.edit { putInt("meal.budget.${profile.country.name}",it) }
    }
    NumberOption("Cooking time",profile.minutes,0..180," min") { p.edit { putInt("cook",it) } }
    Note("Enter 0 for no limit. Prices are estimates.")
    Section("Personal details · Optional")
    Choice("Goal",profile.goal?.label?:"Optional",listOf("None")+MealGoal.entries.map { it.label }) { label ->
        p.edit { putString("meal.goal",MealGoal.entries.find { it.label==label }?.name) }
    }
    Choice("Activity level",profile.activity?.label?:"Optional",listOf("None")+ActivityLevel.entries.map { it.label }) { label ->
        p.edit { putString("meal.activity",ActivityLevel.entries.find { it.label==label }?.name) }
    }
    Measurement("Height",profile.heightCm,120..240,"cm") { p.edit { putInt("meal.height",it?:0) } }
    Measurement("Weight",profile.weightKg,35..350,"kg") { p.edit { putInt("meal.weight",it?:0) } }
    Note("Helm uses these details to suggest meals and portion sizes. They stay on this phone.")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun MealSettingsLink() {
    var open by rememberSaveable { mutableStateOf(false) }
    Entry("Meal preferences","All meals   ›") { open=true }
    if(open) ModalBottomSheet(onDismissRequest={open=false},containerColor=MaterialTheme.colorScheme.surface,
        sheetState=rememberBottomSheetState(SheetValue.Hidden,setOf(SheetValue.Hidden,SheetValue.Expanded))) {
        Column(Modifier.padding(horizontal=edge).padding(bottom=12.dp)) {
            Text("Meal preferences",fontSize=22.sp)
            Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())) { MealPreferences() }
            Primary("Done") { open=false }
        }
    }
}

@Composable internal fun MealIdea(o:Occurrence,r:Routine) {
    val c=LocalContext.current
    val prefs=c.options()
    val pending by remember { Delivery.database(c).records().restorePending() }.collectAsStateWithLifecycle(null)
    if(pending==null) return
    if(pending==true) {
        Note("Meal suggestions are paused while preferences are restored.")
        return
    }
    var review by remember { mutableStateOf(prefs.getBoolean(REVIEW_ALLERGIES,false)) }
    DisposableEffect(prefs) {
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,_ ->
            review=prefs.getBoolean(REVIEW_ALLERGIES,false)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    if(review) {
        Note("Check your allergies after restoring to resume meal suggestions.")
        MealSettingsLink()
        return
    }
    val breakfast=when(r.activityType ?: titleKind(r.category,r.title)) {
        "Breakfast" -> true
        "Lunch","Dinner" -> false
        else -> o.minuteOf(r)<660
    }
    val profile=prefs.mealProfile()
    val options=profile.rank(breakfast,o.date+if(o.minuteOf(r)>=1020) 1 else 0)
    val key="dish.${r.id}"
    var choice by rememberSaveable(o.key) { mutableStateOf(
        if(prefs.getLong("$key.day",Long.MIN_VALUE)==o.day) prefs.getString(key,null) else null) }
    val dish=options.find { it.name==choice }?:options.firstOrNull()
    if(dish==null) {
        if(profile.allergies.any { it !in allergens }) Note("Meal suggestions are paused because an allergy is unknown or unlisted. Choose your own meal.")
        else Note("No meal matches your preferences. Check the cooking time and budget in Meal preferences, or choose your own meal.")
    } else {
        Section(dish.name)
        Note("${dish.minutes} min · about ${dish.cost(profile.country)} ${profile.country.currency} per serving")
        if(profile.activity!=null || profile.heightCm!=null || profile.weightKg!=null)
            Note(profile.serving().label)
        Text(dish.ingredients.joinToString().replaceFirstChar { it.uppercase() })
        Note(dish.directions)
        Note("Check ingredient labels and the risk of cross-contact before cooking.")
        if(options.size>1) TextButton({
            val next=options[(options.indexOf(dish)+1)%options.size].name
            choice=next
            prefs.edit { putString(key,next); putLong("$key.day",o.day) }
        }) { Text("Another idea") }
    }
}
