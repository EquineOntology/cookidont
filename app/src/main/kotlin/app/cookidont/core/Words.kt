package app.cookidont.core

import kotlinx.serialization.Serializable

/** The language of the app itself. Ingredients always carry Cookidoo's standard English name. */
@Serializable
enum class Lang(val label: String, val words: Words) {
    EN("English", english), DE("Deutsch", german), IT("Italiano", italian)
}

/** What pieces of something are called: 1 head, 2 heads, but 3 cloves. */
class Counted(val one: String, val many: String, val loose: String)

class Words(
    /** ShoppingCategory-rpf number to section name, as Cookidoo translates them. */
    val aisles: Map<String, String>,
    /** Unit number to name; units not listed keep the recipe's own word. */
    val units: Map<String, String>,
    /** By ingredient number. */
    val counted: Map<String, Counted>,
    val decimal: Char,
    val asNeeded: String,
    val zest: String,
    val title: String,
    val left: (Int) -> String,
    val allDone: String,
    val updated: (String) -> String,
    val finish: String,
    val other: String,
    val typedByYou: String,
    val checkAtHome: String,
    val atHome: String,
    val leftOut: String,
    val maybeFor: String,
    val forAmount: (String) -> String,
    val alsoTyped: String,
    val inRecipes: String,
    val staple: String,
    val stapleHint: String,
    val details: String,
    val refresh: String,
    val signOut: String,
    val signIn: String,
    val retry: String,
    val pageFailed: String,
    val signInFailed: String,
    val signInExpired: String,
    val serverError: (Int) -> String,
    val offline: String,
    val changed: String,
)

val english = Words(
    aisles = mapOf(
        "1" to "Vegetables & fresh herbs", "2" to "Dairy", "3" to "Meat", "5" to "Spices & seasonings",
        "6" to "Baking, nuts & seeds", "7" to "Cereals & dried legumes", "8" to "Fruit", "9" to "Drinks",
        "10" to "Other", "11" to "Oils & fats", "12" to "Confectionery & snacks", "14" to "Fish & seafood",
        "15" to "Frozen food", "16" to "Preserved products", "17" to "Cold meat & sausage",
    ),
    units = mapOf("11" to "g", "23" to "tsp", "54" to "pieces", "59" to "slices", "65" to "pinch", "69" to "sprig"),
    counted = mapOf("352" to Counted("head", "heads", "cloves")),
    decimal = '.', asNeeded = "as needed", zest = "zest",
    title = "Shopping", left = { "$it to get" }, allDone = "All done", updated = { "Updated at $it" },
    finish = "Finish shopping", other = "Other", typedByYou = "Added by you", checkAtHome = "Check at home",
    atHome = "already at home", leftOut = "left out", maybeFor = "maybe for", forAmount = { "for $it" },
    alsoTyped = "you also added", inRecipes = "In the recipes",
    staple = "I always have this", stapleHint = "Moves it to the bottom, under \"Check at home\"",
    details = "Details", refresh = "Refresh", signOut = "Sign out of Cookidoo",
    signIn = "Sign in with your Cookidoo account", retry = "Try again",
    pageFailed = "Cookidoo's page won't open. Check your connection.", signInFailed = "Sign-in failed. Try again.",
    signInExpired = "Please sign in again. Your list and ticks are still saved.",
    serverError = { "Cookidoo answered with an error ($it)" },
    offline = "Offline: ticks will be sent later", changed = "Cookidoo has changed: the app needs an update",
)

val german = Words(
    aisles = mapOf(
        "1" to "Gemüse & frische Kräuter", "2" to "Milchprodukte", "3" to "Fleisch", "5" to "Gewürze & Würzmittel",
        "6" to "Backzutaten, Nüsse & Kerne", "7" to "Getreide & Hülsenfrüchte", "8" to "Obst", "9" to "Getränke",
        "10" to "Sonstiges", "11" to "Öle & Fette", "12" to "Süßigkeiten & Snacks", "14" to "Fisch & Meeresfrüchte",
        "15" to "Tiefgekühltes", "16" to "Konserven", "17" to "Wurst & Aufschnitt",
    ),
    units = mapOf("11" to "g", "23" to "TL", "54" to "Stück", "59" to "Scheiben", "65" to "Prise", "69" to "Zweig"),
    counted = mapOf("352" to Counted("Knolle", "Knollen", "Zehen")),
    decimal = ',', asNeeded = "nach Bedarf", zest = "Schale",
    title = "Einkauf", left = { "noch $it" }, allDone = "Alles da", updated = { "Aktualisiert um $it" },
    finish = "Einkauf fertig", other = "Sonstiges", typedByYou = "Von dir ergänzt", checkAtHome = "Zu Hause prüfen",
    atHome = "schon zu Hause", leftOut = "weggelassen", maybeFor = "vielleicht für", forAmount = { "für $it" },
    alsoTyped = "auch ergänzt", inRecipes = "In den Rezepten",
    staple = "Habe ich immer zu Hause", stapleHint = "Verschiebt es nach unten zu „Zu Hause prüfen“",
    details = "Details", refresh = "Aktualisieren", signOut = "Von Cookidoo abmelden",
    signIn = "Melde dich mit deinem Cookidoo-Konto an", retry = "Nochmal versuchen",
    pageFailed = "Die Cookidoo-Seite lässt sich nicht öffnen. Prüfe die Verbindung.",
    signInFailed = "Anmeldung fehlgeschlagen. Versuche es nochmal.",
    signInExpired = "Bitte melde dich neu an. Liste und Häkchen bleiben gespeichert.",
    serverError = { "Cookidoo meldet einen Fehler ($it)" },
    offline = "Offline: Häkchen werden später gesendet", changed = "Cookidoo hat sich geändert: App-Update nötig",
)

val italian = Words(
    aisles = mapOf(
        "1" to "Verdure ed erbe fresche", "2" to "Latticini", "3" to "Carne", "5" to "Spezie e condimenti",
        "6" to "Dolci, frutta secca e semi", "7" to "Cereali e legumi secchi", "8" to "Frutta",
        "9" to "Bevande e alcolici", "10" to "Altro", "11" to "Oli e grassi", "12" to "Pasticceria e snack",
        "14" to "Pesce e frutti di mare", "15" to "Surgelati", "16" to "Prodotti confezionati", "17" to "Salumi",
    ),
    units = mapOf(
        "11" to "g", "23" to "cucchiaino", "54" to "pezzi", "59" to "fette", "65" to "pizzico", "69" to "rametto",
    ),
    counted = mapOf("352" to Counted("testa", "teste", "spicchi")),
    decimal = ',', asNeeded = "q.b.", zest = "scorza",
    title = "Spesa", left = { "$it da prendere" }, allDone = "Preso tutto", updated = { "Aggiornata alle $it" },
    finish = "Spesa finita", other = "Altro", typedByYou = "Scritti da te", checkAtHome = "Controlla in casa",
    atHome = "già in casa", leftOut = "lasciati fuori", maybeFor = "forse per", forAmount = { "per $it" },
    alsoTyped = "hai scritto anche", inRecipes = "Nelle ricette",
    staple = "Ce l'ho sempre in casa", stapleHint = "Lo sposta in fondo, sotto \"Controlla in casa\"",
    details = "Dettagli", refresh = "Aggiorna", signOut = "Esci da Cookidoo",
    signIn = "Accedi con il tuo account Cookidoo", retry = "Riprova",
    pageFailed = "La pagina di Cookidoo non si apre. Controlla la connessione.",
    signInFailed = "Accesso non riuscito. Riprova.",
    signInExpired = "Entra di nuovo. La lista e le spunte restano salvate.",
    serverError = { "Cookidoo risponde con un errore ($it)" },
    offline = "Senza rete: invio le spunte appena torna", changed = "Cookidoo è cambiato: l'app va aggiornata",
)
