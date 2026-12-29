package ai.ollie.app

/** Policy uses package names and control metadata, never the value of a secret field. */
internal object ScreenPolicy {
    private val banks = setOf(
        "net.one97.paytm", "com.phonepe.app", "com.google.android.apps.nbu.paisa.user",
        "in.org.npci.upiapp", "com.amazon.pay", "com.whatsapp.payments", "com.dreamplug.androidapp",
        "com.sbi.lotusintouch", "com.sbi.SBIFreedomPlus".lowercase(), "com.sbi.upi",
        "com.snapwork.hdfc", "com.hdfcbank.payzapp", "com.hdfcbank.mobilebanking",
        "com.csam.icici.bank.imobile", "com.axis.mobile", "com.msf.kbank.mobile",
        "com.kotak811mobilebankingapp.instantsavingsupiscanandpayrecharge",
        "com.infrasofttech.indianbank", "com.bankofbaroda.mconnect", "com.bob.bobworld",
        "com.pnb.pnbmb", "com.canarabank.mobility", "com.unionbank.ecommerce.mobile.android",
        "com.idfcfirstbank.optimus", "com.rblbank.mobank", "com.fssbls.indus", "com.fss.indus",
        "com.fedmobile", "com.yesbank", "com.hsbc.hsbcindia", "com.applabs.niopay",
        "com.mobikwik_new", "com.freecharge.android", "com.naviapp", "com.sliceit.hakisa",
        "com.bharatpe.app", "com.mycompany.auamobile", "com.fss.syndmobile"
    )
    private val financial = Regex("""(?:^|[._])(?:upi|bhim|paytm|phonepe|gpay|banking|bank|mobilebanking|netbanking|hdfcbank|icici|sbi|kotak|axisbank|pnb|canarabank|bankofbaroda|unionbank|idfcfirstbank|indusind|yesbank|federalbank|bandhanbank|bobworld)(?:[._]|$)""")
    fun banking(pkg: String): Boolean {
        val name = pkg.lowercase()
        return name in banks || financial.containsMatchIn(name) || banks.any { name.startsWith("$it.") }
    }

    private val paymentClass = Regex("(?i)payment|checkout|upipin|upiactivity|upitransfer|bankingactivity|payactivity")
    fun paymentScreen(pkg: String, activity: String) = banking(pkg) || paymentClass.containsMatchIn(activity)

    private val secret = Regex("""(?i)(?:^|[^a-z])(?:pin|otp|otpinput|pass word|pinentry|pincode|otpfield|pinfield|otpedittext|cvv|cvc|m?pin|password|passcode|passwd|pwd|upi pin|verification code|security code|one time (?:password|code)|authentication code|card number|enter code)(?:[^a-z]|$)|ओटीपी|पासवर्ड|पिन दर्ज|सत्यापन कोड|पासकोड|கடவுச்சொல்|పాస్‌వర్డ్|ಪಾಸ್‌ವರ್ಡ್|പാസ്‌വേഡ്|પાસવર્ડ|ਪਾਸਵਰਡ|পাসওয়ার্ড|ପାସୱାର୍ଡ""")
    private val camel = Regex("([a-z])([A-Z])")
    fun protectedLabel(value: String) = secret.containsMatchIn(
        value.replace(camel, "$1 $2").replace('_',' ').replace('-',' ')
    )
    fun protectedField(password: Boolean, inputType: Int, metadata: String): Boolean {
        val kind = inputType and 15
        val variant = inputType and 0xff0
        return password || (kind == 1 && variant in setOf(0x80, 0x90, 0xe0)) ||
            (kind == 2 && variant == 0x10) || protectedLabel(metadata)
    }

    private val privateClass = Regex("(?i)payment|checkout|banking|upipin|verifyotp|otpauth|pinentry|password")
    fun privateWindow(name: String) = protectedLabel(name) || privateClass.containsMatchIn(name)
    /** Window-state events can lag navigation; only the currently exposed root is authoritative. */
    fun readableWindow(rootClass: String, focusedControlProtected: Boolean) =
        !privateWindow(rootClass) && !focusedControlProtected

    private val cloneLabel = Regex("(?i)whatsapp|instagram|telegram|व्हाट्स|इंस्टाग्राम")
    private val chooserHint = Regex("""(?i)resolveractivity|chooseractivity|dualappresolver|multiappresolver|cloneappchooser|doubleappactivity|multiappactivity|appcloneactivity|choose an instance|doubleinstance|multiappchooser|dualappchooser|appclonechooser|choose (?:an |the )?app|open with|complete action using|select (?:an )?app|select (?:a )?clone|ऐप चुनें|इससे खोलें""")
    fun chooser(pkg: String, window: String, labels: List<String>): Boolean {
        if (chooserHint.containsMatchIn(window) || chooserHint.containsMatchIn(pkg) ||
            pkg == "com.android.intentresolver") return true
        if (pkg.contains("launcher", true) || pkg == "com.android.settings") return false
        val system = pkg == "android" || pkg.startsWith("com.android.") ||
            listOf("vivo", "iqoo", "miui", "coloros", "samsung", "oplus", "oneplus", "huawei", "xiaomi")
                .any { pkg.startsWith("com.$it.") }
        if (!system) return false
        return labels.any { chooserHint.containsMatchIn(it) } ||
            labels.mapNotNull { cloneLabel.find(it)?.value?.lowercase() }
                .groupingBy { it }.eachCount().values.any { it > 1 }
    }
    private val send = Regex("""(?i)(?:^|[^a-z])(?:send|sendmessage|sendbutton|sendbtn|post|publish|submit|bhejo)(?:[^a-z]|$)|भेज|அனுப்பு|పంపు|ಕಳುಹಿಸು|পাঠাও|મોકલો|ਭੇਜ|അയക്ക|ପଠା""")
    fun isSend(label: String) = send.containsMatchIn(label.replace(camel, "$1 $2"))
}

internal data class LiveScreen(
    val pkg: String, val window: Int, val title: String, val keyboard: Boolean, val dialog: Boolean,
    val chooser: Boolean, val editors: List<IndexedNode>, val loading: Boolean
) {
    fun editor(): IndexedNode? {
        if (loading || chooser || ScreenPolicy.banking(pkg) || pkg.isBlank()) return null
        if (editors.any { ScreenPolicy.protectedLabel(it.resourceId + " " + it.hint + " " + it.description) }) return null
        val valid = editors.filter { it.editable && it.enabled && it.visible }
        valid.singleOrNull { it.focused }?.let { return it }
        if (dialog) return null
        val chat = valid.filter { node ->
            Regex("""(?i)\b(?:message|chat|reply|entry|composer|compose|मैसेज|संदेश)\b""")
                .containsMatchIn((node.resourceId.substringAfterLast('/') + " " + node.hint + " " + node.description).replace('_', ' '))
        }
        return chat.singleOrNull() ?: valid.singleOrNull()
    }
    fun sameDestination(other: LiveScreen) = pkg == other.pkg && window == other.window &&
        title == other.title && dialog == other.dialog && !chooser && !other.chooser
    fun matchesLaunch(target: String) = pkg == target && !chooser && !loading && !dialog
}

internal object Shield {
    @Volatile var active = false
        private set
    var changed: ((Boolean) -> Unit)? = null
    fun update(block: Boolean) {
        if (active == block) return
        active = block
        changed?.invoke(block)
    }
}
