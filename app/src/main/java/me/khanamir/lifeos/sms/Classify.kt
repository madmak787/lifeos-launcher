package me.khanamir.lifeos.sms

/**
 * On-phone SMS sorting. Pure Kotlin (tested in CI): a message can be in several categories at once, e.g. a bank
 * text that is both a transaction and a bill. India's business senders carry a TRAI suffix (-P promotional,
 * -S service, -T transactional, -G government) which is used first; the words in the message do the rest.
 */
enum class Cat(val label: String) {
    PERSONAL("Personal"), OTP("OTP"), BANK("Banking"), BILLS("Bills"), ORDERS("Orders"), TRAVEL("Travel"),
    UPDATES("Updates"), OFFERS("Offers"), SPAM("Spam");
    companion object {
        fun of(s: String?) = values().firstOrNull { it.name == s }
        /** Shown in "Important" unless you change it in Settings. */
        val IMPORTANT_DEFAULT = setOf(PERSONAL, OTP, BANK, BILLS, ORDERS, TRAVEL)
    }
}

/** Who sent it: a person's number or a business header like "VM-HDFCBK-S". */
object Sender {
    private val HEADER = Regex("^([A-Za-z]{2})-([A-Za-z0-9]{2,11})(?:-([PSTGpstg]))?$")
    class Info(val business: Boolean, val root: String, val suffix: Char?)

    fun info(address: String?): Info {
        val a = address.orEmpty().trim()
        val m = HEADER.find(a)
        if (m != null) return Info(true, m.groupValues[2].uppercase(), m.groupValues[3].firstOrNull()?.uppercaseChar())
        val business = a.isNotEmpty() && a.any { it.isLetter() } && !a.contains('@')
        return Info(business, if (business) a.uppercase() else a, null)
    }
    fun isBusiness(address: String?) = info(address).business

    /**
     * The same company reaches you as VM-HDFCBK-S, AD-HDFCBK-S, JD-HDFCBK-S… (operator and circle codes differ):
     * one conversation. Its promotional (-P) header stays separate so offers never bury transactions.
     */
    fun groupKey(address: String?, digitsKey: (String?) -> String): String {
        val i = info(address)
        // Service, transactional, government and plain headers (-S, -T, -G, none) are one conversation; offers (-P) stay apart.
        return if (i.business) "b:" + i.root + (if (i.suffix == 'P') "-P" else "") else "n:" + digitsKey(address).ifEmpty { address.orEmpty() }
    }

    private val NAMES = mapOf(
        "HDFCBK" to "HDFC Bank", "HDFCBN" to "HDFC Bank", "ICICIB" to "ICICI Bank", "ICICIT" to "ICICI Bank", "SBIINB" to "SBI", "SBIUPI" to "SBI", "SBIPSG" to "SBI", "CBSSBI" to "SBI", "ATMSBI" to "SBI",
        "AXISBK" to "Axis Bank", "KOTAKB" to "Kotak Bank", "KMBANK" to "Kotak Bank", "PNBSMS" to "PNB", "BOBTXN" to "Bank of Baroda", "CANBNK" to "Canara Bank", "UNIONB" to "Union Bank", "IDFCFB" to "IDFC FIRST Bank",
        "INDUSB" to "IndusInd Bank", "YESBNK" to "Yes Bank", "AUBANK" to "AU Bank", "FEDBNK" to "Federal Bank",
        "JIOINF" to "Jio", "JIOPAY" to "Jio", "JIOSVC" to "Jio", "AIRTEL" to "Airtel", "AIRSLF" to "Airtel", "VICARE" to "Vi", "VIINFO" to "Vi", "BSNLIN" to "BSNL",
        "AMAZON" to "Amazon", "AMAZIN" to "Amazon", "FLPKRT" to "Flipkart", "MYNTRA" to "Myntra", "SWIGGY" to "Swiggy", "ZOMATO" to "Zomato", "BLINKT" to "Blinkit", "ZEPTON" to "Zepto", "BIGBSK" to "BigBasket",
        "PAYTMB" to "Paytm", "PAYTM" to "Paytm", "PHONPE" to "PhonePe", "GPAYIN" to "Google Pay", "CREDIN" to "CRED",
        "IRCTCI" to "IRCTC", "IRCTC" to "IRCTC", "INDIGO" to "IndiGo", "AIRIND" to "Air India", "UBERIN" to "Uber", "OLACAB" to "Ola", "RAPIDO" to "Rapido", "MMTRIP" to "MakeMyTrip",
        "UIDAI" to "UIDAI (Aadhaar)", "EPFOHO" to "EPFO", "ITDEPT" to "Income Tax", "NPCI" to "NPCI", "CBDT" to "Income Tax", "DIGILK" to "DigiLocker", "FASTAG" to "FASTag", "NHAI" to "NHAI",
    )
    /** "HDFC Bank" for HDFCBK, else the header itself. */
    fun display(address: String?): String { val i = info(address); return if (i.business) NAMES[i.root] ?: i.root else address.orEmpty() }
    fun suffixLabel(c: Char?) = when (c) { 'P' -> "Promotional"; 'S' -> "Service"; 'T' -> "Transactional"; 'G' -> "Government"; else -> null }
}

object Classify {
    private fun has(b: String, words: List<String>) = words.any { b.contains(it) }
    private val BILL = listOf("bill ", "bill.", "bill,", "bill is", "due date", "due on", "due by", "payment due", "overdue", "recharge", "plan expir", "will expire", "expires on", "expiring", "emi ", "emi.", "premium", "statement", "minimum amount", "min amt", "min. amt", "electricity", "postpaid", "renewal")
    private val ORDER = listOf("order", "shipped", "dispatched", "out for delivery", "delivered", "delivery", "courier", "awb", "tracking", "package", "parcel", "shipment")
    private val TRAVEL = listOf("pnr", "flight", "boarding", "train", "coach", "berth", "irctc", "bus ", "seat no", "check-in", "web check", "cab ", "ride", "your driver", "trip", "departure", "terminal", "fastag", "toll")
    private val PROMO = listOf("offer", " sale", "discount", "cashback", "% off", "flat ", "coupon", "deal", "win ", "won ", "free ", "hurry", "limited period", "limited time", "click", "shop now", "buy ", "exclusive", "upgrade now",
        "pre-approved", "preapproved", "loan of", "eligible for", "unsubscribe", "to opt out", "to stop", "t&c", "tnc", "lowest price", "best price", "get up to", "avail", "apply now")

    /** Categories for one message. [business] from the sender; [suffix] its TRAI letter if any. */
    fun of(body: String, business: Boolean, suffix: Char?): Set<Cat> {
        val b = body.lowercase()
        val out = LinkedHashSet<Cat>()
        if (!business) out.add(Cat.PERSONAL)
        val otp = Otp.find(body) != null
        val txn = Money.parse(body) != null
        if (otp) out.add(Cat.OTP)
        if (txn) out.add(Cat.BANK)
        if (business || otp || txn) {
            if (has(b, BILL)) out.add(Cat.BILLS)
            if (has(b, ORDER) && !otp) out.add(Cat.ORDERS)
            if (has(b, TRAVEL)) out.add(Cat.TRAVEL)
        }
        if (business) {
            when (suffix) {
                'P' -> out.add(Cat.OFFERS)
                'G' -> out.add(Cat.UPDATES)
            }
            // Words only mark an offer when it isn't an OTP or a transaction (those often end with "T&C" or a pitch).
            if (!otp && !txn && suffix != 'T' && suffix != 'G' && has(b, PROMO)) out.add(Cat.OFFERS)
            if (out.isEmpty()) out.add(Cat.UPDATES)
        }
        return out
    }
}

/** One-time codes: a 4–8 digit code near words like OTP, code or password. Amounts and card digits are skipped. */
object Otp {
    private val KEY = Regex("(otp|one[ -]time|verification|verify|passcode|password|security code|login code|auth|\\bcode\\b|\\bpin\\b)", RegexOption.IGNORE_CASE)
    private val NUM = Regex("(?<![\\d.,])(\\d{4,8})(?![\\d%])")
    fun find(body: String): String? {
        val k = KEY.find(body) ?: return null
        val low = body.lowercase()
        val cands = NUM.findAll(body).filter { m ->
            val before = low.substring(maxOf(0, m.range.first - 6), m.range.first)
            val last = before.trimEnd().lastOrNull()
            !(before.contains("rs") || before.contains("inr") || before.contains("₹") || last == 'x' || last == '*' || before.contains("a/c") || before.contains("+91"))
        }.toList()
        if (cands.isEmpty()) return null
        // The code after the keyword (within a sentence or two), else the closest one before it.
        val after = cands.firstOrNull { it.range.first > k.range.first && it.range.first - k.range.last < 80 }
        val pick = after ?: cands.filter { it.range.last < k.range.first && k.range.first - it.range.last < 50 }.lastOrNull() ?: return null
        return pick.groupValues[1]
    }
}

/** Bank and wallet messages: amount, debit or credit, account digits, balance. */
object Money {
    class Txn(val amount: Double, val debit: Boolean, val account: String?, val balance: Double?)
    private val AMT = Regex("(?:rs\\.?|inr|₹)\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE)
    private val ACCT = Regex("(?:a/c|a/c no|ac|acct|account|card)[^0-9x*\\n]{0,14}[x*]+\\s*(\\d{3,6})", RegexOption.IGNORE_CASE)
    private val BAL = Regex("(?:avl\\.? bal|avbl bal|available balance|avail bal|bal(?:ance)?)[^0-9\\n]{0,24}?(?:rs\\.?|inr|₹)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE)
    private val DEBIT = Regex("\\b(debited|spent|withdrawn|paid|sent|purchase|deducted|dr\\.?|debit)\\b", RegexOption.IGNORE_CASE)
    private val CREDIT = Regex("\\b(credited|received|deposited|refund(?:ed)?|cr\\.?|credit(?:ed)? to your)\\b", RegexOption.IGNORE_CASE)
    private val PITCH = Regex("(offer|loan of|pre-?approved|eligible|get up to|apply now|limit of|cashback of up to|win )", RegexOption.IGNORE_CASE)

    fun parse(body: String): Txn? {
        if (PITCH.containsMatchIn(body)) return null
        val amt = AMT.find(body) ?: return null
        val d = DEBIT.find(body); val c = CREDIT.find(body)
        if (d == null && c == null) return null
        // "Rs 500 debited from A/c XX12 … credited to VPA x@y": the first word says what happened to you.
        val debit = when { d == null -> false; c == null -> true; else -> d.range.first < c.range.first }
        val amount = amt.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        if (amount <= 0) return null
        val bal = BAL.findAll(body).firstOrNull { it.range.first != amt.range.first }?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()
        return Txn(amount, debit, ACCT.find(body)?.groupValues?.get(1), bal)
    }

    fun format(v: Double): String {
        val whole = v.toLong(); val paise = Math.round((v - whole) * 100)
        val s = whole.toString()
        // Indian grouping: 12,34,567
        val g = if (s.length <= 3) s else { val head = s.dropLast(3); head.reversed().chunked(2).joinToString(",").reversed() + "," + s.takeLast(3) }
        return "₹" + g + if (paise > 0) "." + paise.toString().padStart(2, '0') else ""
    }
}
