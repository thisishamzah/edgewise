package app.edgewise

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

fun toolChecks() {
    val tz = TimeZone.getTimeZone("Europe/Amsterdam")
    fun at(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0) = GregorianCalendar(tz).apply { clear(); set(y, mo - 1, d, h, mi) }
    val now = at(2026, 12, 17, 11, 40)
    fun title(q: String) = Tools.answer(q, now)?.title
    fun eq(q: String, want: String?) = title(q).let { check("'$q' want $want got $it", it == want) }

    eq("10 km in miles", "6.213712 mi"); eq("72 f to c", "22.22222 °C"); eq("-40c in f", "-40 °F"); eq("10 in in cm", "25.4 cm"); eq("10 cm in in", "3.937008 in")
    eq("10 in to cm", "25.4 cm"); eq("1,5 l in ml", "1500 ml"); eq("1.500,5 g to kg", "1.5005 kg"); eq("5 kg in lbs", "11.02311 lb"); eq("100 km/h in mph", "62.13712 mph")
    eq("2 gb in mb", "2000 MB"); eq("90 min to h", "1.5 h"); eq("3 square feet in m2", "0.2787091 m²"); eq("1 ha in m2", "10000 m²"); eq("500000000 m to km", "500000 km")
    eq("5 kg in km", null); eq("10 apples in boxes", null); eq("5 kg", null); eq("spotify", null); eq("time", null); eq("live in hope", null); eq("", null)
    eq("time in tokyo", "19:40"); eq("karachi time", "15:40"); eq("time in pakistan", "15:40"); eq("time new york", "05:40"); eq("screen time", null); eq("time in kathmandu", "16:25")
    eq("days until 25 dec", "8 days"); eq("days until 1 jan", "15 days"); eq("until dec 18", "1 day"); eq("days since 1 jan 2026", "350 days"); eq("days until 31 feb", null)
    eq("1 jan 2026 to 5 mar 2026", "63 days"); eq("in 45 days", "Sunday 31 January 2027"); eq("3 weeks from 1 jan 2027", "Friday 22 January 2027"); eq("2 months ago", "Saturday 17 October 2026")
    eq("25-12-2026", "Friday 25 December 2026"); eq("2026-12-25", "Friday 25 December 2026"); eq("week number", "Week 51"); eq("week", null); eq("45 days", null)
    eq("25 mrt to 30 mrt", "5 days"); eq("#f80", "#FF8800"); check("colour int", Tools.answer("#ff8800", now)?.color == 0xFFFF8800.toInt())
    eq("days until 1 apr 2027", "105 days") // crosses the clock change

    fun cmd(q: String, want: Command?, n: Calendar = now) = Phrases.parse(q, n).let { check("'$q'\n        want $want\n        got  $it", it == want) }
    fun rem(q: String, text: String, at: Calendar?, repeat: String = "", sure: Boolean = true) = cmd(q, Command.Remind(text, at?.timeInMillis, repeat, sure))
    fun ev(q: String, text: String, at: Calendar, min: Int = 60, allDay: Boolean = false, repeat: String = "", sure: Boolean = true) = cmd(q, Command.Event(text, at.timeInMillis, min, allDay, repeat, sure))

    // Now is Thursday 17 December 2026, 11:40
    cmd("timer 10 min", Command.Timer(600, "")); cmd("10 min timer", Command.Timer(600, "")); cmd("set a timer for 1h 30m pasta", Command.Timer(5400, "pasta"))
    cmd("timer 5", Command.Timer(300, "")); cmd("Timer 90 seconds Eggs", Command.Timer(90, "Eggs")); cmd("timer", null); cmd("timer 0", null); cmd("timer 1,5 uur", Command.Timer(5400, ""))
    cmd("start a 5 minute timer", Command.Timer(300, "")); cmd("timer for ten minutes", Command.Timer(600, "")); cmd("half an hour timer", Command.Timer(1800, "")); cmd("10m timer tea", Command.Timer(600, "tea"))
    cmd("timer 2:30", Command.Timer(150, "")); cmd("set timer 1 hour and 15 minutes for laundry", Command.Timer(4500, "laundry")); cmd("timer an hour", Command.Timer(3600, ""))

    cmd("alarm 7:30", Command.Alarm(7, 30, "")); cmd("alarm 7pm Gym", Command.Alarm(19, 0, "Gym")); cmd("wake me up at 6.45", Command.Alarm(6, 45, "")); cmd("alarm 25", null)
    cmd("alarm 12 am", Command.Alarm(0, 0, "")); cmd("wekker 7", Command.Alarm(7, 0, "")); cmd("alarm", null); cmd("alarmed", null); cmd("alarm 7:75", null)
    cmd("set an alarm for 6 am tomorrow", Command.Alarm(6, 0, "")); cmd("alarm in 20 minutes", Command.Alarm(12, 0, "")); cmd("wake me at half past six", Command.Alarm(6, 30, ""))
    cmd("alarm 7 every weekday", Command.Alarm(7, 0, "", listOf(2, 3, 4, 5, 6))); cmd("alarm every monday and wed at 8", Command.Alarm(8, 0, "", listOf(2, 4)))
    cmd("alarm 25 dec 9:00", Command.Remind("Alarm", at(2026, 12, 25, 9).timeInMillis)); cmd("set alarm 0715", null); cmd("alarm 5", Command.Alarm(5, 0, ""))

    // Reminders: the time can be anywhere
    rem("remind me to pay rent at 9pm", "pay rent", at(2026, 12, 17, 21)); rem("remind me at 9pm to pay rent", "pay rent", at(2026, 12, 17, 21)); rem("Remind me at 9 PM pay rent", "pay rent", at(2026, 12, 17, 21))
    rem("remind me to pay rent 9pm", "pay rent", at(2026, 12, 17, 21)); rem("remind me to pay rent at 9", "pay rent", at(2026, 12, 17, 21)); rem("remind me to pay rent at 9 p.m.", "pay rent", at(2026, 12, 17, 21))
    rem("remind me to pay rent at 21:00", "pay rent", at(2026, 12, 17, 21)); rem("remind me pay rent tonight", "pay rent", at(2026, 12, 17, 20)); rem("remind me to pay rent tonight at 9", "pay rent", at(2026, 12, 17, 21))
    rem("remind me to call Sara in 2 hours", "call Sara", at(2026, 12, 17, 13, 40)); rem("remind me in an hour to call Sara", "call Sara", at(2026, 12, 17, 12, 40)); rem("remind laundry in 1 h 15 min", "laundry", at(2026, 12, 17, 12, 55))
    rem("remind me in 10 min to check the oven", "check the oven", at(2026, 12, 17, 11, 50)); rem("remind me in half an hour to check the oven", "check the oven", at(2026, 12, 17, 12, 10))
    rem("remind me to pay rent tomorrow", "pay rent", at(2026, 12, 18, 9)); rem("remind me tomorrow to pay rent", "pay rent", at(2026, 12, 18, 9)); rem("remind me to pay rent tomorrow at 8pm", "pay rent", at(2026, 12, 18, 20))
    rem("remind me to pay rent tomorrow 9", "pay rent", at(2026, 12, 18, 9)); rem("remind me tomorrow morning to pay rent", "pay rent", at(2026, 12, 18, 9)); rem("remind me tomorrow evening at 7 to pay rent", "pay rent", at(2026, 12, 18, 19))
    rem("remind me tomorrow at 3 to pay rent", "pay rent", at(2026, 12, 18, 15)); rem("reminder standup at 9:15", "standup", at(2026, 12, 18, 9, 15)); rem("remind me bins today at 18:00", "bins", at(2026, 12, 17, 18))
    rem("remind me bins today at 8", "bins", at(2026, 12, 17, 20)); rem("remind me on friday to send the report", "send the report", at(2026, 12, 18, 9)); rem("remind me next monday at 10 to email Tom", "email Tom", at(2026, 12, 21, 10))
    rem("remind me to send report fri at 4pm", "send report", at(2026, 12, 18, 16)); rem("remind me on 25 dec to call mum", "call mum", at(2026, 12, 25, 9)); rem("remind me to renew passport on 3 feb at noon", "renew passport", at(2027, 2, 3, 12))
    rem("remind me 25/12 at 10:00 presents", "presents", at(2026, 12, 25, 10)); rem("remind me to water plants in 3 days", "water plants", at(2026, 12, 20, 9)); rem("remind me to cancel trial in 2 weeks at 10:00", "cancel trial", at(2026, 12, 31, 10))
    rem("remind me next week to book flights", "book flights", at(2026, 12, 24, 9)); rem("remind me at quarter past two to stretch", "stretch", at(2026, 12, 17, 14, 15)); rem("remind me at 4 o'clock to stretch", "stretch", at(2026, 12, 17, 16))
    rem("remind me to buy 2 eggs at 5pm", "buy 2 eggs", at(2026, 12, 17, 17)); rem("remind me to pay 2.50 tomorrow at 10", "pay 2.50", at(2026, 12, 18, 10)); rem("remind me to read chapter 12 tomorrow", "read chapter 12", at(2026, 12, 18, 9))
    rem("remind me to take the 10 m cable at 6pm", "take the 10 m cable", at(2026, 12, 17, 18)); rem("remind me to buy sun cream", "buy sun cream", null); rem("remind me to ask May about the march", "ask May about the march", null)
    rem("remind me to call Sara", "call Sara", null); rem("don't forget to call Sara", "call Sara", null); rem("add a reminder to call Sara at 5pm", "call Sara", at(2026, 12, 17, 17)); rem("set a reminder for 5pm: call Sara", "call Sara", at(2026, 12, 17, 17))
    rem("task buy milk", "buy milk", null, sure = false); rem("todo: buy milk", "buy milk", null); rem("task manager", "manager", null, sure = false); cmd("remind me", null); cmd("remind me at 9pm", null)
    rem("remind me every day at 22:00 to take vitamins", "take vitamins", at(2026, 12, 17, 22), "FREQ=DAILY"); rem("remind me to pay rent every month on the 1st at 9:00", "pay rent", at(2027, 1, 1, 9), "FREQ=MONTHLY")
    rem("remind me every monday at 9:00 to send report", "send report", at(2026, 12, 21, 9), "FREQ=WEEKLY;BYDAY=MO"); rem("remind me every thursday at 10:00 standup", "standup", at(2026, 12, 24, 10), "FREQ=WEEKLY;BYDAY=TH")
    rem("remind me every weekday at 8:30 to log hours", "log hours", at(2026, 12, 18, 8, 30), "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR")
    rem("herinner me aan de was over 2 uur", "de was", at(2026, 12, 17, 13, 40)); rem("herinner me om 21:00 aan de huur", "de huur", at(2026, 12, 17, 21)); rem("herinner me morgen om 9 uur aan de huur", "de huur", at(2026, 12, 18, 9))
    rem("herinner me om half acht vanavond aan de was", "de was", at(2026, 12, 17, 19, 30))

    // Events
    ev("add event lunch with Ali friday 13:00-14:00", "lunch with Ali", at(2026, 12, 18, 13)); ev("meeting with Tom tomorrow at 3pm for 30 min", "Meeting with Tom", at(2026, 12, 18, 15), 30)
    ev("schedule dentist 5 jan 14:30", "dentist", at(2027, 1, 5, 14, 30)); ev("event birthday Sara 25 dec", "birthday Sara", at(2026, 12, 25), 1440, true); ev("appointment barber saturday from 1 to 2pm", "barber", at(2026, 12, 19, 13))
    ev("dentist friday 14:00", "dentist", at(2026, 12, 18, 14), sure = false); ev("pay rent tomorrow 9pm", "pay rent", at(2026, 12, 18, 21), sure = false); ev("event gym every tuesday 19:00", "gym", at(2026, 12, 22, 19), repeat = "FREQ=WEEKLY;BYDAY=TU")
    ev("add event team call mon 10-11:30", "team call", at(2026, 12, 21, 10), 90)

    // People, places, music
    cmd("call Sara", Command.Person("call", "Sara", "")); cmd("bel Sara de Vries", Command.Person("call", "Sara de Vries", "")); cmd("whatsapp Sara: running late", Command.Person("whatsapp", "Sara", "running late"))
    cmd("text Tom saying I'm here", Command.Person("text", "Tom", "I'm here")); cmd("navigate to Rotterdam Centraal", Command.Navigate("Rotterdam Centraal")); cmd("route naar Utrecht", Command.Navigate("Utrecht"))
    cmd("play lofi beats on spotify", Command.Play("lofi beats", "spotify")); cmd("play store", Command.Play("store", "")); check("play store is a guess", Phrases.parse("play store", now)?.sure == false)

    cmd("note Buy milk", Command.Note("Buy milk")); cmd("note: x", Command.Note("x")); cmd("notes", null); cmd("note", null); cmd("notebook app", null); cmd("add a note that the code is 12", Command.Note("the code is 12"))
    cmd("take note: call at 9pm", Command.Note("call at 9pm")); cmd("jot down idea", Command.Note("idea")); cmd("new note buy milk", Command.Note("buy milk")); cmd("note to self: sleep", Command.Note("sleep"))
    for (plain in listOf("spotify", "maps", "youtube music", "ns", "settings", "whatsapp", "7 eleven", "area 51", "windows 11", "12,50*3", "10 km in miles", "time in tokyo", "days until 25 dec", "in 45 days", "chrome", "camera", "sunday times", "may", "05-12-2026", "call", "text"))
        cmd(plain, null)

    cmd("message Sara: on my way", Command.Person("message", "Sara", "on my way")); cmd("sms Tom", Command.Person("text", "Tom", ""))

    // Phone numbers
    fun num(q: String, want: String?) = Dial.parse(q).let { d -> check("number '$q' want $want got ${d?.digits} ${d?.sure}", (d?.let { it.digits + if (it.sure) "!" else "?" }) == want) }
    num("0612345678", "0612345678!"); num("06 12 34 56 78", "0612345678!"); num("+31 6 12345678", "+31612345678!"); num("06-12345678", "0612345678!"); num("(010) 123 4567", "0101234567!".takeIf { false })
    num("010-1234567", "0101234567!"); num("0092 300 1234567", "00923001234567!"); num("112", "112!"); num("1234", "1234?"); num("2026", "2026?"); num("100-20", null); num("12.50", null); num("12,50", null)
    num("12", null); num("3*4", null); num("06abc", null); num("12345678901234567", null); num("06 12", "0612?"); num("", null)
    check("same number, two spellings", Dial.matches("0612345678", "+31 6 12345678") && Dial.matches("+31612345678", "06-12345678") && Dial.matches("0031612345678", "0612345678"))
    check("part of a number", Dial.matches("1234", "+31 6 12345678") && Dial.matches("0612", "+31612345678") && !Dial.matches("999", "+31612345678") && !Dial.matches("0612345679", "+31612345678"))

    // Currency
    val rates = mapOf("EUR" to 1.0, "USD" to 1.25, "PKR" to 320.0, "ALL" to 98.0, "TRY" to 50.0)
    fun money(q: String, want: String?, home: String = "EUR") {
        val a = Money.parse(q, rates.keys)
        val to = a?.to?.firstOrNull() ?: if (a?.from == home) "USD" else home
        val got = a?.let { Money.convert(it, to, rates) }?.let { Money.show(it, to) }
        check("money '$q' want $want got $got", got == want)
    }
    money("100 eur to pkr", "32,000.00 PKR"); money("€50 in usd", "62.50 USD"); money("50 dollars in euro", "40.00 EUR"); money("$25", "20.00 EUR"); money("20 usd", "16.00 EUR"); money("1.000 eur in usd", "1,250.00 USD")
    money("1,000.50 usd to eur", "800.40 EUR"); money("12,50 eur in usd", "15.63 USD"); money("5k pkr to eur", "15.63 EUR"); money("eur pkr", "320.00 PKR"); money("1 pkr to eur", "0.00313 EUR"); money("100 all to eur", "1.02 EUR")
    money("5 all", null); money("100 try to eur", "2.00 EUR"); money("eur 100 to usd", "125.00 USD"); money("euro", null); money("10 km in miles", null); money("5 apples", null); money("50 cent", null); money("rs 3200", "10.00 EUR"); money("10000 rupees in eur", "31.25 EUR")

    fun many(q: String, want: List<String>?, mine: List<String> = emptyList()) = Money.parse(q, rates.keys + "BDT", mine).let { check("money list '$q' want $want got ${it?.to}", it?.to == want) }
    many("100 eur to pkr and usd", listOf("PKR", "USD")); many("100 eur to pkr, usd, try", listOf("PKR", "USD", "TRY")); many("100 eur naar usd en pkr", listOf("USD", "PKR")); many("€1,000.50 in usd + pkr", listOf("USD", "PKR"))
    many("100 eur to pkr, usd and try", listOf("PKR", "USD", "TRY")); many("100 eur to pkr/pkr", listOf("PKR")); many("100 eur to pkr and apples", null); many("go to x, y", null); many("100 eur", emptyList())
    many("20 bdt", null); many("20 bdt", emptyList(), listOf("EUR", "BDT")); many("bdt eur", listOf("EUR"), listOf("BDT")); many("100 eur to pkr and ", null); many("100 eur to ,", null)

    // Getting around
    fun go(q: String, from: String, to: String, by: String = "transit", at: Calendar? = null, sure: Boolean = true) = cmd(q, Command.Travel(from, to, by, at?.timeInMillis, sure))
    go("train to Utrecht", "", "Utrecht"); go("trein naar Den Haag Centraal", "", "Den Haag Centraal"); go("train from Rotterdam to Utrecht", "Rotterdam", "Utrecht"); go("trein van Delft naar Leiden", "Delft", "Leiden")
    go("train Rotterdam to Utrecht", "Rotterdam", "Utrecht", sure = false); go("bus 38 to Schiedam", "", "Schiedam"); go("ov naar Coolsingel 40", "", "Coolsingel 40"); go("public transport to Schiphol", "", "Schiphol"); go("metro to Beurs", "", "Beurs")
    go("bike to Kralingse Plas", "", "Kralingse Plas", "bicycling"); go("fiets naar werk", "", "werk", "bicycling"); go("walk to Markthal", "", "Markthal", "walking"); go("take the train to Breda", "", "Breda"); go("to Amsterdam by train", "", "Amsterdam")
    go("from Delft to Amsterdam by train", "Delft", "Amsterdam"); go("naar Gouda met de trein", "", "Gouda"); go("navigate to Breda by bike", "", "Breda", "bicycling"); go("train to Utrecht tomorrow 9:00", "", "Utrecht", at = at(2026, 12, 18, 9))
    go("train to Sunderland", "", "Sunderland"); go("train to Maarn", "", "Maarn"); go("train to Monnickendam", "", "Monnickendam"); cmd("navigate to Utrecht", Command.Navigate("Utrecht")); cmd("training", null); cmd("bus", null); cmd("train simulator", null); cmd("bike shop", null)

    // Copied text
    fun clip(text: String, vararg want: String, address: Float = 0f) = Copied.find(text, now, rates.keys, listOf("EUR", "PKR"), address).map { "${it.what}:${it.text}" }.let { check("copied '$text' want ${want.toList()} got $it", it == want.toList()) }
    clip("Call me at 06-12345678 tomorrow", "PHONE:06-12345678"); clip("+31 6 1234 5678", "PHONE:+31 6 1234 5678"); clip("Tel: (010) 123 4567", "PHONE:010 123 4567")
    clip("https://www.bol.com/nl/p/x/123456789/?a=0612345678", "LINK:https://www.bol.com/nl/p/x/123456789/?a=0612345678"); clip("see www.ns.nl.", "LINK:https://www.ns.nl"); clip("mail tom@x.nl or 0612345678", "MAIL:tom@x.nl", "PHONE:0612345678")
    clip("Coolsingel 40, 3011 AD Rotterdam", "PLACE:Coolsingel 40, 3011 AD Rotterdam"); clip("Gemeente Rotterdam\nCoolsingel 40\n3011AD Rotterdam", "PLACE:Coolsingel 40, 3011AD Rotterdam"); clip("We meet at Witte de Withstraat 12, Rotterdam.", "PLACE:Witte de Withstraat 12, Rotterdam")
    clip("52.0907, 5.1214", "PLACE:52.0907, 5.1214"); clip("1600 Amphitheatre Pkwy, Mountain View", "PLACE:1600 Amphitheatre Pkwy, Mountain View", address = 0.9f)
    clip("The total is \$1,250.00 incl", "AMOUNT:\$1,250.00"); clip("25 usd", "AMOUNT:25 usd"); clip("€ 12,50", "AMOUNT:€ 12,50"); clip("Dentist 5 jan 14:30", "EVENT:Dentist 5 jan 14:30")
    clip("hunter2"); clip("NL91ABNA0417164300"); clip("Order 2026-0012345"); clip("123456"); clip("Tr0ub4dor&3"); clip("version 1.2.3"); clip("10 apples"); clip("0000 0000"); clip("")

    // Calendar ranges. Now is Thursday 17 December 2026, 11:40.
    val day = 86_400_000L
    val t0 = now.timeInMillis
    fun h(id: Long, inDays: Double, hours: Double = 1.0) = (t0 + (inDays * day).toLong()).let { Happening(id, "e$id", it, it + (hours * 3_600_000).toLong(), false, "", it) }
    val events = listOf(h(1, 0.1), h(2, 2.0), h(2, 3.0), h(2, 4.0), h(3, 6.0), h(4, 40.0), h(5, 900.0), h(6, -0.2), h(7, -30.0), h(7, -23.0), h(8, -1.0, 72.0))
    fun search(days: Int, hours: Int = 0) = Agenda.arrange(events, now, days, hours).filter { it.second }.map { it.first.id }
    fun panel(hours: Int, days: Int = -1) = Agenda.arrange(events, now, days, hours).map { it.first }.filter { it.end > t0 && it.begin < Agenda.panelEnd(t0, hours) }.map { it.id }
    check("next 3 days ${search(3)}", search(3) == listOf(8L, 6L, 1L, 2L)); check("next week ${search(7)}", search(7) == listOf(8L, 6L, 1L, 2L, 3L))
    check("all future ${search(Agenda.FUTURE)}", search(Agenda.FUTURE) == listOf(8L, 6L, 1L, 2L, 3L, 4L, 5L)); check("all ${search(Agenda.ALL)}", search(Agenda.ALL) == listOf(8L, 6L, 1L, 2L, 3L, 4L, 5L, 7L))
    check("panel day ${panel(24)}", panel(24) == listOf(8L, 1L)); check("panel repeats ${panel(98)}", panel(98, 3) == listOf(8L, 1L, 2L, 2L, 2L)); check("panel beyond search ${panel(-1, 3)}", panel(-1, 3) == listOf(8L, 1L, 2L, 2L, 2L, 3L, 4L, 5L))
    check("panel off", Agenda.arrange(events, now, 3, 0).all { it.second })
    val ams = TimeZone.getTimeZone("Europe/Amsterdam")
    check("all-day starts at local midnight", Agenda.local(GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { clear(); set(2027, 2, 28) }.timeInMillis, ams) == GregorianCalendar(ams).apply { clear(); set(2027, 2, 28) }.timeInMillis)

    // Habits: a made-up month of somebody's phone, up to Thursday 17 December 2026.
    val hab = Habits()
    fun open(key: String, daysAgo: Int, h: Int, m: Int = 0, before: String? = null) { val c = now.clone() as Calendar; c.add(Calendar.DATE, -daysAgo); c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, m); hab.add(key, c.timeInMillis, before, tz) }
    fun weekend(daysAgo: Int) = (now.clone() as Calendar).apply { add(Calendar.DATE, -daysAgo) }.get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }
    for (d in 1..14) {
        for (h in 8..22) open("whatsapp", d, h, 10)
        if (!weekend(d)) { open("ns", d, 7, 50); open("teams", d, 9, 5); open("outlook", d, 9, 20, "teams"); open("teams", d, 13, 30) } else { open("f1", d, 14); open("f1", d, 15) }
        open("netflix", d, 21, 30); if (d == 3) open("once", d, 9)
    }
    fun guess(daysAhead: Int, h: Int, m: Int = 0, last: String? = null) = hab.predict((now.clone() as Calendar).apply { add(Calendar.DATE, daysAhead); set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m) }.timeInMillis, last, tz)
    check("Friday morning ${guess(1, 7, 45)}", guess(1, 7, 45).first() == "ns"); check("Friday 9:10 ${guess(1, 9, 10)}", guess(1, 9, 10).take(3).toSet() == setOf("teams", "outlook", "whatsapp") || guess(1, 9, 10).take(2).toSet() == setOf("teams", "outlook"))
    check("Saturday afternoon ${guess(2, 14, 30)}", guess(2, 14, 30).first() == "f1" && "teams" !in guess(2, 14, 30).take(2)); check("evening ${guess(1, 21, 30)}", guess(1, 21, 30).first() == "netflix"); check("night ${guess(1, 3)}", guess(1, 3).isEmpty())
    check("seen once says nothing", "once" !in guess(1, 9)); check("after teams comes outlook ${guess(1, 13, 30, "teams")}", guess(1, 13, 30, "teams").indexOf("outlook") in 0..1)
    val back = Habits.read(hab.write()); check("habits survive saving", back.predict(now.timeInMillis, null, tz) == hab.predict(now.timeInMillis, null, tz) && back.size == hab.size); check("damaged file starts afresh", Habits.read("x\ty").size == 0 && Habits.read("").size == 0)
    hab.fade(now.timeInMillis); hab.fade(now.timeInMillis + 21 * day); check("still there after three weeks", hab.size > 3); hab.fade(now.timeInMillis + 400 * day); check("gone after a year", hab.size == 0)

    // What fits: a phone of 411 by 730 usable, then smaller and larger ones
    check("columns on a phone", Fit.cols(Fit.room(411, true, 92), 48, false) == 6); check("with names", Fit.cols(Fit.room(411, true, 92), 48, true) == 6); check("large icons", Fit.cols(Fit.room(411, true, 92), 64, false) == 5); check("small icons", Fit.cols(Fit.room(411, true, 92), 36, false) == 8)
    check("narrow phone", Fit.cols(Fit.room(320, true, 92), 48, false) == 5); check("panel is narrower", Fit.cols(Fit.room(411, false, 60), 48, false) == 3); check("tablet", Fit.cols(Fit.room(900, true, 92), 48, false) == 10)
    check("rows on a phone ${Fit.rows(Fit.free(730, true, 234, true, 100, 0), 48, false)}", Fit.rows(Fit.free(730, true, 234, true, 100, 0), 48, false) == 5); check("rows with names", Fit.rows(Fit.free(730, true, 234, true, 100, 0), 48, true) == 3)
    check("no room still gives a row", Fit.rows(Fit.free(300, true, 234, true, 100, 0), 48, true) == 1); check("panel rows", Fit.rows(Fit.free(730, false, 234, true, 50, 0), 48, false) == 2)
    check("counts", Fit.count(5, 2, 0) == 10 && Fit.count(5, 2, 7) == 7 && Fit.count(5, 2, 30) == 10 && Fit.count(5, 0, 0) == Int.MAX_VALUE && Fit.count(5, 0, 8) == 8)

    check("more air, fewer rows", Fit.rows(Fit.free(730, true, 234, true, 100, 0), 48, false, 16) == 4); check("no keyboard, more rows", Fit.rows(Fit.free(730, true, 0, true, 100, 0), 36, false) == 11)
    check("no padding", Fit.pitch(Fit.room(408, true, 92), 6, 36) == 65); check("the old one-handed look", Fit.pitch(Fit.room(408, true, 92, 80), 6, 36) == 52); check("still six columns", Fit.cols(Fit.room(408, true, 92, 80), 36, false) == 6); check("two icons stay together", Fit.pitch(392, 2, 36) == 80); check("silly padding still shows something", Fit.cols(Fit.room(360, true, 92, 400), 48, false) == 1)

    fun luck(q: String, want: String?) = Chance.parse(q).let { a -> check("luck '$q' want $want", a?.let { "${it.tool} ${it.count} ${it.low}-${it.high}" } == want) }
    luck("flip a coin", "coin 1 0-1"); luck("Coin flip", "coin 1 0-1"); luck("kop of munt", "coin 1 0-1"); luck("roll dice", "dice 1 1-6"); luck("roll a die", "dice 1 1-6"); luck("roll 2 dice", "dice 2 1-6"); luck("2d20", "dice 2 1-20"); luck("d8", "dice 1 1-8"); luck("gooi 3 dobbelstenen", "dice 3 1-6")
    luck("random 1-50", "random 1 1-50"); luck("random number between 10 and 5", "random 1 5-10"); luck("pick a number from 1 to 10", "random 1 1-10"); luck("random -5 to 5", "random 1 -5-5"); luck("random", null); luck("coin", null); luck("99d6", null); luck("d1", null); luck("3d", null)

    fun near(a: Double, b: Double) = kotlin.math.abs(a - b) < 0.01
    Tilt.of(0.0, 0.0, 9.81).let { check("lying flat", it.flat && near(it.across, 0.0) && near(it.along, 0.0)) }; Tilt.of(0.0, 9.81, 0.0).let { check("standing straight", !it.flat && near(it.across, 0.0)) }; Tilt.of(9.81, 0.0, 0.0).let { check("on its side", !it.flat && near(it.across, 0.0)) }
    Tilt.of(9.81 * Math.sin(Math.toRadians(5.0)), 0.0, 9.81 * Math.cos(Math.toRadians(5.0))).let { check("right side five degrees up ${it.across}", it.flat && near(it.across, 5.0)) }; Tilt.of(9.81 * Math.sin(Math.toRadians(3.0)), 9.81 * Math.cos(Math.toRadians(3.0)), 0.0).let { check("standing three degrees off", near(it.across, 3.0)) }
    Tilt.of(0.0, -9.81, 0.0).let { check("upside down is straight too", near(it.across, 0.0)) }; check("no reading", Tilt.of(0.0, 0.0, 0.0).across == 0.0)
    check("headings", listOf(0.0, 359.8, -90.0, 46.0, 337.4, 337.6).map { Tilt.heading(it) } == listOf("N 0\u00b0", "N 0\u00b0", "W 270\u00b0", "NE 46\u00b0", "NW 337\u00b0", "N 338\u00b0"))

    check("moment today", Tools.moment(at(2026, 12, 17, 14).timeInMillis, false, now) == "Today 14:00")
    val xmas = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { clear(); set(2026, 11, 18) }.timeInMillis
    check("all-day uses UTC date", Tools.moment(xmas, true, now) == "Tomorrow")
    val bm = Bookmarks.parse("<DT><A HREF=\"https://a.nl/?x=1&amp;y=2\" ADD_DATE=\"1\">Tom &amp; Co</A>\n<DT><a href=\"https://b.nl\"></a><A HREF=\"javascript:x\">no</A>")
    check("bookmarks $bm", bm == listOf("Tom & Co" to "https://a.nl/?x=1&y=2", "https://b.nl" to "https://b.nl"))
}
