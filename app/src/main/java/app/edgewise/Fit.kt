package app.edgewise

/** How many icons fit next to and above each other. Sizes are in dp. Plain arithmetic, so it can be tested. */
object Fit {
    /** An icon keeps a little air around it, and a name needs some width. */
    fun cols(room: Int, icon: Int, names: Boolean): Int = (room / maxOf(icon + 10, if (names) 60 else 0)).coerceIn(1, 12)

    fun rows(free: Int, icon: Int, names: Boolean, air: Int = 5): Int = (free / rowHeight(icon, names, air)).coerceIn(1, 12)

    /** [air] is the space above and below an icon. */
    fun rowHeight(icon: Int, names: Boolean, air: Int = 5) = icon + 6 + 2 * air + if (names) 25 else 0

    /** How wide one icon's place is: spread over the room there is, but never so far apart that a short row falls to pieces. */
    fun pitch(room: Int, cols: Int, icon: Int): Int = minOf(room / cols, icon + 44)

    /** The width icons get, as the panel itself works it out. */
    fun room(screen: Int, full: Boolean, widthPct: Int, padding: Int = 0): Int = if (full) (minOf(screen, 640) - 16 - padding).coerceAtLeast(60) else (minOf(screen, 480) - 16) * widthPct / 100 - 16

    /** The height left for icons once the search field, the keyboard, recent searches, headings and lines have theirs. */
    fun free(screen: Int, full: Boolean, keys: Int, chips: Boolean, maxPct: Int, liftPct: Int, headings: Boolean = false): Int {
        val fixed = 70 + 24 + (if (headings) 30 else 0) + (if (chips) 50 else 0)
        return if (full) screen - fixed - keys else (screen - screen * liftPct / 100) * maxPct / 100 - 16 - 24 - fixed
    }

    /** How many things a section shows. 0 rows is as many as needed, 0 items fills the rows. */
    fun count(cols: Int, rows: Int, items: Int): Int {
        val most = if (rows == 0) Int.MAX_VALUE else cols * rows
        return if (items == 0) most else minOf(items, most)
    }
}
