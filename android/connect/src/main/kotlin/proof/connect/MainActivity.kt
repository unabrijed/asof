package proof.connect

import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators.*
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import java.time.LocalDate
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ink=Color(0xff101010)
private val highlight=Color(0xffF2F2F2)
private val paper=Color(0xffF7F7F7)
private val muted=Color(0xff595959)
private val shape=RoundedCornerShape(22.dp)
private val silver=Color(0xffD0D0D0)
private val axisDate=DateTimeFormatter.ofPattern("d MMM",Locale.ENGLISH)
private val stamp=DateTimeFormatter.ofPattern("dd MMM yyyy  ·  HH:mm",Locale.ENGLISH).withZone(ZoneId.systemDefault())
private enum class Page { WELCOME, LOCKED, HOME, CHOOSE, DETAILS, DEMOS, MANUAL, APPROVE, ACCOUNTS, HISTORY, SETTINGS }

class MainActivity : ComponentActivity() {
    private val local by lazy { Local(applicationContext) }
    private var page by mutableStateOf(Page.LOCKED)
    private val display by lazy { getSharedPreferences("asof_display",MODE_PRIVATE) }
    private var concealed by mutableStateOf(false)
    private var dashboard by mutableStateOf<Dashboard?>(null)
    private var region by mutableStateOf("")
    private var name by mutableStateOf("")
    private var bankRegion by mutableStateOf("")
    private var pickedName by mutableStateOf("")
    private var pickedCode by mutableStateOf("")
    private var focusEntry=false
    private var manualId by mutableStateOf("")
    private fun deviceRegion():String {
        val locales=resources.configuration.locales
        return defaultRegion(List(locales.size()) { locales[it] })
    }
    private var bank by mutableStateOf(Bank.DEMO)
    private var daily by mutableStateOf(true)
    private var message by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var confirm by mutableStateOf(false)
    private var choices by mutableStateOf(emptyList<Connection>())
    private var ready by mutableStateOf<Set<Bank>?>(null)
    private var pending by mutableStateOf<Pending?>(null)
    private var auth:CancellationSignal?=null
    private var task:Job?=null
    private var generation=0
    private var exporting by mutableStateOf<Row?>(null)
    private var sealing by mutableStateOf<Row?>(null)
    private var export:ByteArray?=null
    // The picker stops this activity, which locks the journal. The file is ready before the picker opens.
    private val saveExport=registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val bytes=export
        export=null
        if(uri!=null) lifecycleScope.launch {
            val saved=bytes!=null && withContext(Dispatchers.IO) {
                runCatching { checkNotNull(contentResolver.openOutputStream(uri,"wt")).use { it.write(bytes) } }.isSuccess
            }
            message=if(saved) "Export saved. Share it only with someone you trust."
                else "Could not save the export. Unlock and export it again."
        }
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        // A cold start has no matching in-memory approval.
        if(intent.action==Intent.ACTION_VIEW) intent.data=null
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        region=deviceRegion()
        concealed=display.getBoolean("hidden",false)
        if(!local.exists()) page=Page.WELCOME
        setContent {
            MaterialTheme(colorScheme=lightColorScheme(primary=ink,onPrimary=Color.White,background=paper,
                onBackground=ink,surface=paper,onSurface=ink,secondaryContainer=highlight,secondary=ink,primaryContainer=highlight,
                onPrimaryContainer=ink,onSecondaryContainer=ink,surfaceTint=ink,
                surfaceVariant=highlight,onSurfaceVariant=muted,outline=Color(0xff777777),
                outlineVariant=Color(0xffDDDDDD),tertiary=ink,error=ink,onError=Color.White,
                errorContainer=highlight,onErrorContainer=ink,surfaceContainerHigh=Color.White),
                shapes=Shapes(extraSmall=RoundedCornerShape(14.dp))) { Screen() }
        }
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        if(intent.action!=Intent.ACTION_VIEW) return
        val link=intent.dataString ?: return
        intent.data=null
        val next=pending?.receive(link,BuildConfig.GATEWAY,SystemClock.elapsedRealtime()) ?: return
        pending=next
    }
    override fun onStop() {
        if(page!=Page.WELCOME || local.exists()) {
            generation++
            task?.cancel()
            dashboard=null
            choices=emptyList()
            name=""
            region=""
            bankRegion=""
            pickedName=""
            pickedCode=""
            focusEntry=false
            manualId=""
            busy=false
            confirm=false
            exporting=null
            sealing=null
            message=""
            page=Page.LOCKED
        }
        super.onStop()
    }
    override fun onDestroy() {
        auth?.cancel()
        auth=null
        super.onDestroy()
    }
    private fun go(to:Page) { message=""; confirm=false; exporting=null; sealing=null; page=to }
    private fun back() {
        choices=emptyList()
        go(when(page) {
            Page.APPROVE,Page.ACCOUNTS -> if(pickedName.isEmpty()) Page.DEMOS else Page.CHOOSE
            Page.DETAILS,Page.DEMOS -> Page.CHOOSE
            else -> Page.HOME
        })
    }
    private fun <T> io(action:()->T, done:(T)->Unit) {
        if(busy) return
        busy=true
        message=""
        val active=generation
        task=lifecycleScope.launch {
            try {
                val result=withContext(Dispatchers.IO) { action() }
                if(active==generation) done(result)
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                if(active==generation) message=when(e) {
                    is Problem -> e.hint
                    is java.io.IOException -> "Connection interrupted. Check your network and try again."
                    else -> "Could not validate or save this record. Check the selected account and try again."
                }
            } finally { if(active==generation) busy=false }
        }
    }
    private fun unlock(create:Boolean) {
        if(auth!=null || busy) return
        if(!getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            message="Set a screen lock in Android settings to protect your records."
            return
        }
        val signal=CancellationSignal()
        auth=signal
        BiometricPrompt.Builder(this).setTitle(if(create) "Protect your profile" else "Unlock AsOf")
            .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL).build()
            .authenticate(signal,mainExecutor,object:BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult) {
                    if(signal!==auth) return
                    auth=null
                    val who=name.trim().ifEmpty { "My profile" }
                    val where=region
                    io({
                        if(create && !local.exists()) local.profile(who,where)
                        local.dashboard()
                    }) { d ->
                        dashboard=d
                        bankRegion=d.profile.region
                        go(if(d.summaries.isEmpty() && d.manual.isEmpty() && pending==null) Page.CHOOSE else Page.HOME)
                    }
                }
                override fun onAuthenticationError(code:Int,error:CharSequence) {
                    auth=null
                    message="Use your device screen lock to continue."
                }
            })
    }
    private fun update(target:Page,block:()->Unit) {
        io({ block(); local.dashboard() }) { dashboard=it; choices=emptyList(); go(target) }
    }
    private fun present(accounts:List<Connection>) {
        if(accounts.isEmpty()) throw Problem("No supported test account was found. Check the account currency.")
        choices=accounts
        go(Page.ACCOUNTS)
    }
    private fun connect(request:StarlingRequest?=null,bunqSecret:String="") {
        require(BuildConfig.DEMO && (request==null || bank==Bank.STARLING))
        when(bank) {
            Bank.PLAID -> {
                val auto=daily
                update(Page.HOME) {
                    val (link,first)=Banks().plaidDemo()
                    local.connect(link,auto,first=first)
                }
            }
            Bank.SIMPLEFIN -> {
                val auto=daily
                update(Page.HOME) { local.connect(SimpleFinDemo.connect(Https),auto) }
            }
            Bank.DEMO -> {
                val auto=daily
                update(Page.HOME) { local.connect(Connection(Bank.DEMO,account="sample"),auto) }
            }
            Bank.BUNQ -> io({
                val banks=Banks()
                banks.bunqAccounts(banks.registerBunq(bunqSecret.ifEmpty { banks.createBunq() }))
            },::present)
            Bank.STARLING,Bank.TRUELAYER -> {
                val provider=bank
                val expected=if(provider==Bank.TRUELAYER) "auth.truelayer-sandbox.com" else "oauth-sandbox.starlingbank.com"
                val (secret,challenge)=challenges()
                val started=SystemClock.elapsedRealtime()
                val params=request?.startParams(challenge) ?: mapOf("flow" to "android-v1","challenge" to challenge)
                io({ Https.exchange(provider.prefix+"/start",params) }) { data ->
                    val url=Uri.parse(data.text("url"))
                    val state=data.text("state")
                    require(url.scheme=="https" && url.encodedAuthority==expected &&
                        url.getQueryParameter("state")==state && state.matches(Regex("[A-Za-z0-9_-]{43}")) &&
                        url.getQueryParameter("code_challenge")==challenge &&
                        url.getQueryParameter("code_challenge_method")=="S256" &&
                        url.getQueryParameter("redirect_uri")=="https://"+BuildConfig.GATEWAY+provider.prefix+"/callback")
                    if(provider==Bank.STARLING) {
                        val scopes=setOf("account-list:read","balance:read")
                        val expectedScopes=if(request?.identifiers==true) scopes+"account-identifier:read"+"account-holder-name:read" else scopes
                        require(url.getQueryParameter("scope")?.split(' ')?.toSet()==expectedScopes)
                    }
                    pending=Pending(provider,state,secret,data.text("ticket"),daily,started,request=request)
                    lifecycleScope.launch {
                        delay((started+APPROVAL_MS-SystemClock.elapsedRealtime()).coerceAtLeast(0))
                        if(pending?.state==state) {
                            pending=null
                            if(page==Page.HOME) message="Approval expired. Choose the bank again."
                        }
                    }
                    startActivity(Intent(Intent.ACTION_VIEW,url))
                }
            }
        }
    }
    private fun finishFlow(p:Pending) {
        if(pending!==p || busy || !p.ready) return
        pending=null
        bank=p.provider
        daily=p.daily
        fun load():List<Connection> {
            val response=Https.exchange(p.provider.prefix+"/finish",p.exchange(SystemClock.elapsedRealtime()))
            val link=authorize(response,p.provider)
            return if(p.provider==Bank.TRUELAYER) Banks().trueLayerAccounts(link)
                else Banks().starlingAccounts(link,p.request ?: StarlingRequest("",false))
        }
        if(p.request?.upgrade==true) update(Page.HISTORY) { local.upgradeStarling(load().single()) }
        else io(::load,::present)
    }

    @Composable private fun ActionButton(label:String,primary:Boolean=true,ok:Boolean=true,onClick:()->Unit) {
        val colors=if(primary) ButtonDefaults.buttonColors(ink,Color.White) else ButtonDefaults.buttonColors(Color(0xffEAEAEA),ink)
        Button(onClick,Modifier.fillMaxWidth().heightIn(min=52.dp),enabled=ok&&!busy,
            shape=RoundedCornerShape(50),colors=colors) { Text(label,fontSize=16.sp,fontWeight=FontWeight.SemiBold) }
    }
    @Composable private fun ScreenTitle(t:String) = Text(t,fontSize=31.sp,lineHeight=36.sp,letterSpacing=(-1.1).sp,fontWeight=FontWeight.SemiBold,color=ink)
    @Composable private fun Note(t:String) = Text(t,color=muted,lineHeight=21.sp,fontSize=14.sp)
    @Composable private fun Panel(content:@Composable ColumnScope.()->Unit) {
        Column(Modifier.fillMaxWidth().background(Color.White,shape).border(1.dp,Color(0xffEAEAEA),shape).padding(18.dp),
            verticalArrangement=Arrangement.spacedBy(9.dp),content=content)
    }
    @Composable private fun BalancePanel(content:@Composable ColumnScope.()->Unit) {
        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(ink,Color(0xff292929))),shape)
            .padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            CompositionLocalProvider(LocalContentColor provides Color.White) { content() }
        }
    }

    @Composable private fun Screen() {
        val current=page
        val atRoot=current in listOf(Page.HOME,Page.LOCKED,Page.WELCOME)
        BackHandler(!atRoot || busy) { if(!busy) back() }
        val directory=remember(bankRegion,atRoot) { LazyListState() }
        var query by remember(bankRegion,atRoot) { mutableStateOf("") }
        Box(Modifier.fillMaxSize().background(paper)) {
            key(current) {
                val scrolling=if(current==Page.CHOOSE) Modifier else Modifier.verticalScroll(rememberScrollState())
                Column(Modifier.align(Alignment.TopCenter).widthIn(max=620.dp).fillMaxSize().safeDrawingPadding().imePadding().then(scrolling)
                    .padding(horizontal=20.dp,vertical=14.dp).enterDirectory(!atRoot),
                    verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically) {
                            Image(androidx.compose.ui.res.painterResource(R.drawable.asof_wordmark),"AsOf",Modifier.width(72.dp).height(23.dp))
                            if(BuildConfig.DEMO) Text("DEMO",Modifier.padding(start=8.dp)
                                .background(highlight,RoundedCornerShape(6.dp)).padding(horizontal=6.dp,vertical=3.dp),
                                fontSize=11.sp,lineHeight=14.sp,fontWeight=FontWeight.Bold)
                        }
                        if(!atRoot) TextButton(::back,enabled=!busy) { Text("Back") }
                        if(current==Page.HOME) TextButton({
                            region=dashboard!!.profile.region
                            name=dashboard!!.profile.name
                            go(Page.SETTINGS)
                        },enabled=!busy) { Text("Profile") }
                    }
                    HorizontalDivider(color=Color(0xffDEDEDE))
                    if(busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Note("Checking your request…")
                    }
                    if(message.isNotEmpty()) Text(message,Modifier.semantics { liveRegion=LiveRegionMode.Polite }.fillMaxWidth().background(highlight,shape).padding(14.dp),color=ink,fontWeight=FontWeight.Medium)
                    when(current) {
                        Page.WELCOME,Page.SETTINGS -> ProfileForm()
                        Page.LOCKED -> {
                            Spacer(Modifier.height(32.dp))
                            ScreenTitle("Welcome back")
                            Note("Unlock to read your last saved balance and history on this phone.")
                            ActionButton("Unlock") { if(local.exists()) unlock(false) else go(Page.WELCOME) }
                        }
                        Page.HOME -> Home(dashboard!!)
                        Page.CHOOSE -> Choose(query,directory) { query=it }
                        Page.DETAILS -> BankForm()
                        Page.DEMOS -> Demos(dashboard!!)
                        Page.MANUAL -> ManualHistory(dashboard!!.manual.single { it.id==manualId })
                        Page.APPROVE -> Approve()
                        Page.ACCOUNTS -> {
                            ScreenTitle("Choose a test account")
                            Note("Only the selected account will be logged. Check the ending before you connect.")
                            choices.forEach { link ->
                                if(link.bank==Bank.STARLING) key(link.account) {
                                    StarlingInfo(link.account,link.identifiers,link)
                                }
                                ActionButton("Connect "+link.bank.title+"  ·  …"+link.account.takeLast(6)) {
                                    val auto=daily
                                    update(Page.HOME) { local.connect(link,auto) }

                                }
                            }
                        }
                        Page.HISTORY -> History(dashboard!!.summaries.single { it.bank==bank })
                    }
                }
            }
        }
    }

    @Composable private fun ProfileForm() {
        val creating=page==Page.WELCOME
        if(creating) {
            Spacer(Modifier.height(8.dp))
            Column {
                Text("Your balance,",fontSize=38.sp,lineHeight=48.sp,letterSpacing=(-2).sp,fontWeight=FontWeight.Medium)
                Text("offline.",fontSize=48.sp,lineHeight=53.sp,letterSpacing=(-1.7).sp,
                    fontFamily=FontFamily.Serif,fontStyle=FontStyle.Italic)
            }
            Note("Save your balance by hand. Read your last entry even when your bank’s app is down.")
        } else ScreenTitle("Your profile")
        CountryPicker("Country of residence",region,!busy) { region=it }
        if(creating && region.isNotEmpty() && region==deviceRegion())
            Note("Used to suggest banks. You can change it later.")
        OutlinedTextField(name,{ if(it.length<=32) name=it },Modifier.fillMaxWidth(),
            singleLine=true,enabled=!busy,shape=RoundedCornerShape(14.dp),label={Text("Nickname (optional)")})
        ActionButton(if(creating) "Create local profile" else "Save changes",ok=region in countries) {
            if(creating) unlock(true) else {
                val who=name.trim().ifEmpty { "My profile" }
                val where=region
                update(Page.HOME) { local.profile(who,where) }
            }
        }
        if(creating) Note((if(BuildConfig.DEMO) "Test accounts only. " else "Offline journal. ")+
            "Your screen lock protects this log. Deleting the app erases it.")
        else TextButton({confirm=true},enabled=!busy) { Text("Delete profile and all records",color=ink,fontWeight=FontWeight.SemiBold) }
        if(confirm) Confirm("Delete this profile and all bank history?") {
            io({local.erase()}) { dashboard=null; pending=null; name=""; region=deviceRegion(); go(Page.WELCOME) }
        }
    }

    @Composable private fun BankChoice(label:String,onClick:()->Unit) {
        Row(Modifier.fillMaxWidth().clickable(enabled=!busy,role=Role.Button,onClick=onClick)
            .heightIn(min=52.dp).padding(horizontal=18.dp,vertical=10.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f),fontWeight=FontWeight.Medium)
            Text("›",color=muted,fontSize=22.sp)
        }
    }

    @Composable private fun ColumnScope.Choose(query:String,state:LazyListState,search:(String)->Unit) {
        ScreenTitle("Choose a bank")
        BankList(Modifier.fillMaxWidth().weight(1f),bankRegion,query,state,{bankRegion=it},search) { pick ->
            pickedName=pick
            pickedCode=searchIfsc(bankRegion,query)
            if(BuildConfig.DEMO && bankRegion=="GB" && pick in listOf(STARLING_BANK,PLAID_BANK,MOCK_BANK)) {
                bank=when(pick) {
                    STARLING_BANK -> Bank.STARLING
                    MOCK_BANK -> Bank.TRUELAYER
                    else -> Bank.PLAID
                }
                daily=true
                go(if(dashboard!!.summaries.any { it.bank==bank }) Page.HISTORY else Page.APPROVE)
            } else go(Page.DETAILS)
        }
        if(BuildConfig.DEMO) ActionButton("Test connections",false) { pickedName=""; go(Page.DEMOS) }
    }

    @Composable private fun BankTitle(region:String,name:String,label:String=name) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            BankLogo(region,name)
            ScreenTitle(label)
        }
    }

    @Composable private fun BankForm() {
        val kind=bankCode(bankRegion)
        var rawCode by remember { mutableStateOf(pickedCode) }
        var enteredName by remember { mutableStateOf<String?>(null) }
        var ending by remember { mutableStateOf("") }
        val code=cleanCode(rawCode)
        val detected=if(kind==BankCode.IFSC) indianBanks[code.take(4)] else null
        val bankName=pickedName.ifEmpty { enteredName ?: detected.orEmpty() }
        val issue=codeIssue(bankRegion,code,bankName.trim())
        if(pickedName.isEmpty()) ScreenTitle("Other bank") else BankTitle(bankRegion,pickedName)
        var currency by remember { mutableStateOf(currencyChoices(bankRegion).first()) }
        Note(flag(bankRegion)+"  "+country(bankRegion)+"  ·  Manual log")
        CurrencyPicker(bankRegion,currency,!busy) { currency=it }
        Panel {
            OutlinedTextField(rawCode,{ if(it.length<=24) rawCode=it },Modifier.fillMaxWidth(),
                enabled=!busy,singleLine=true,label={Text(kind.label+" (optional)")},
                isError=issue!=null && code.length>=6,
                supportingText={Text(issue ?: kind.hint)},
                keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Characters,
                    keyboardType=if(kind.numeric) KeyboardType.Number else KeyboardType.Ascii))
            if(pickedName.isEmpty()) {
                OutlinedTextField(bankName,{ if(it.length<=80) enteredName=it },Modifier.fillMaxWidth(),
                    enabled=!busy,singleLine=true,label={Text("Bank name")})
            }
            OutlinedTextField(ending,{ if(it.length<=4 && it.all { c->c in '0'..'9' }) ending=it },
                Modifier.fillMaxWidth(),enabled=!busy,singleLine=true,label={Text("Last 4 digits (optional)")},
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
        }
        if(ending.isNotEmpty() && ending.length<4) Note("Enter all four digits or leave this field blank.")
        Note((if(BuildConfig.DEMO) "Use test details only. " else "")+"No bank is contacted. You’ll enter your balance next.")
        ActionButton("Save bank",ok=bankName.isNotBlank() && issue==null && (ending.isEmpty() || ending.length==4)) {
            val details=BankDetails(bankRegion,bankName.trim(),code,ending)
            io({ local.addBank(details,currency) to local.dashboard() }) { (id,updated) ->
                dashboard=updated
                manualId=id
                go(Page.MANUAL)
            }
        }
    }

    @Composable private fun Demos(d:Dashboard) {
        if(!BuildConfig.DEMO) return
        ScreenTitle("Test connections")
        CountryPicker("Bank country",bankRegion,!busy) { bankRegion=it }
        val connected=d.summaries.map { it.bank }.toSet()
        fun choose(b:Bank) { bank=b; daily=true; go(Page.APPROVE) }
        val providers=localProviders(bankRegion).filterNot { it in connected }
        if(providers.isNotEmpty()) Panel {
            if(Bank.BUNQ in providers) {
                Note("EUR test account. bunq signs every balance.")
                ActionButton("Continue with bunq",false) { choose(Bank.BUNQ) }
            } else if(BuildConfig.GATEWAY.isBlank()) Note("UK sandboxes are unavailable in this build.")
            else {
                val enabled=ready
                Text("UK test connections",fontWeight=FontWeight.SemiBold)
                for(b in providers) {
                    val label=if(b==Bank.PLAID) "Plaid · "+PLAID_BANK else b.title
                    if(enabled?.contains(b)==true) ActionButton("Continue with "+label) { choose(b) }
                    else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text(label,Modifier.weight(1f))
                        Note(if(enabled==null) "Not checked" else "Setup pending")
                    }
                }
                ActionButton(if(enabled==null) "Check availability" else "Check again",false) {
                    io({ Https.providers() }) { ready=it }
                }
            }
        }
        val samples=listOf(Bank.SIMPLEFIN,Bank.DEMO).filterNot { it in connected }
        if(samples.isNotEmpty()) {
            Note("Sample accounts for any country")
            Column(Modifier.fillMaxWidth().clip(shape).background(Color.White)) {
                if(Bank.SIMPLEFIN in samples) BankChoice("SimpleFIN  ·  Online USD") { choose(Bank.SIMPLEFIN) }
                if(Bank.DEMO in samples) BankChoice("Practice bank  ·  Offline GBP") { choose(Bank.DEMO) }
            }
        } else if(providers.isEmpty()) Note("No more test connections here. Try another country.")
    }
    @Composable private fun StarlingForm() {
        var raw by remember { mutableStateOf("") }
        var visible by remember { mutableStateOf(false) }
        var details by remember { mutableStateOf(false) }
        val request=StarlingRequest(raw.trim().lowercase(Locale.ROOT),details)
        BankTitle("GB",STARLING_BANK)
        Note("Sandbox only. Approve access in Starling, then choose a GBP test account.")
        Panel {
            OutlinedTextField(raw,{ if(it.length<=40) raw=it },Modifier.fillMaxWidth(),
                singleLine=true,enabled=!busy,label={ Text("Account number or ID (optional)") },
                visualTransformation=if(visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                trailingIcon={ TextButton({visible=!visible}) { Text(if(visible) "Hide" else "Show") } })
            Note(when {
                request.byNumber && !details -> "Turn on name, number and sort code to match this number."
                !request.valid -> "Use an 8-digit number or Starling account UUID."
                else -> "Leave blank to see all approved accounts. Matching happens on this phone."
            })
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Name, number and sort code",Modifier.weight(1f))
                Switch(details,{details=it},enabled=!busy)
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Log daily",Modifier.weight(1f))
                Switch(daily,{daily=it},enabled=!busy)
            }
        }
        Note("AsOf keeps the connection and 30 days of balances on this phone. Its server exchanges and renews access. With the switch on, each balance is saved with the name, number and sort code.")
        if(BuildConfig.GATEWAY.isBlank()) Note("Starling sandbox is unavailable in this build.")
        else ActionButton("Request connection",ok=request.valid) { connect(request) }
        ActionButton("Log manually",false) { starlingManual() }
    }

    private fun starlingManual() {
        bankRegion="GB"
        pickedName=STARLING_BANK
        pickedCode=""
        go(Page.DETAILS)
    }

    @Composable private fun StarlingInfo(id:String,identifiers:Boolean,choice:Connection?=null) {
        var shown by remember(id) { mutableStateOf(false) }
        var details by remember(id) { mutableStateOf<StarlingDetails?>(null) }
        var unavailable by remember(id) { mutableStateOf(false) }
        TextButton({
            shown=!shown
            details=null
            unavailable=false
            if(shown && identifiers) io({
                if(choice!=null) Banks().starlingDetails(choice) else local.starlingDetails(id)
            }) {
                details=it
                unavailable=it==null
            }
        },enabled=!busy) { Text(if(shown) "Hide details" else "Show details  ·  …"+id.takeLast(6)) }
        if(shown) Panel {
            Note("Account ID")
            Text(id)
            details?.let {
                Text("Account number   "+it.number)
                Text("Sort code   "+it.sortCode)
            }
            if(unavailable) Note("No UK number and sort code returned for this account.")
            if(!identifiers && choice==null) {
                Note("Approve extra read access in Starling to save the name, number and sort code with each balance.")
                ActionButton("Allow name, number and sort code",false) { connect(StarlingRequest(id,true,upgrade=true)) }
            }
        }
    }

    @Composable private fun Approve() {
        if(!BuildConfig.DEMO) return
        if(bank==Bank.STARLING) return StarlingForm()
        ScreenTitle(when(bank) {
            Bank.PLAID -> PLAID_BANK
            Bank.TRUELAYER -> MOCK_BANK
            else -> "Connect "+bank.title
        })
        if(bank in listOf(Bank.PLAID,Bank.TRUELAYER) && BuildConfig.GATEWAY.isBlank()) {
            Note("This sandbox is unavailable in this build.")
            return
        }
        Note(when(bank) {
            Bank.TRUELAYER -> "Choose Mock Bank in the TrueLayer sandbox. Use the public test username john and password doe. Approve account lists and balances, then return here. AsOf renews access through its server."
            Bank.PLAID -> "Create a fictional Plaid sandbox account. AsOf’s server will retrieve the current sample balance. It keeps no balance history. The currency comes from Plaid."
            Bank.SIMPLEFIN -> "Connect to SimpleFIN’s demo server for a sample USD checking balance. Only the balance is requested. Your profile stays on this phone."
            Bank.DEMO -> "Create an example GBP account here. Every entry is simulated."
            Bank.BUNQ -> "Connect a fictional bunq customer. bunq signs each balance, so someone else can check it. Your profile stays on this phone."
            Bank.STARLING -> return
        })
        var secret by remember { mutableStateOf("") }
        val key=secret.trim()
        if(bank==Bank.BUNQ) Panel {
            OutlinedTextField(secret,{ if(it.length<=240) secret=it },Modifier.fillMaxWidth(),
                singleLine=true,enabled=!busy,label={ Text("Sandbox key (optional)") },
                visualTransformation=PasswordVisualTransformation(),isError=key.isNotEmpty() && !bunqKey(key),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
            Note(if(key.isEmpty() || bunqKey(key)) "Paste a key from an existing bunq sandbox user. Leave blank to ask for a new one, which bunq sometimes pauses."
                else "Use a key that starts with sandbox_. Never enter a real bunq key.")
        }
        Panel {
            Text("What gets saved",fontWeight=FontWeight.Bold)
            Note("AsOf encrypts the latest balance for each of 30 recorded days, plus the connection details, on this phone. Some bank responses include extra account details.")
            Note("This app makes no payments. You can pause checks or erase the log at any time.")
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Log daily",Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                Switch(daily,{daily=it},enabled=!busy)
            }
            Note(if(daily) "Checks run in the background when Android allows. Missed days stay blank."
              else "Only check when I tap refresh.")
        }
        ActionButton(when(bank) {
            Bank.PLAID -> "Fetch Plaid balance"
            Bank.TRUELAYER -> "Open Mock Bank"
            Bank.SIMPLEFIN -> "Fetch sample balance"
            Bank.DEMO -> "Start demo"
            Bank.BUNQ -> if(key.isEmpty()) "Create test account" else "Connect"
            Bank.STARLING -> "Approve in browser"
        },ok=bank!=Bank.BUNQ || key.isEmpty() || bunqKey(key)) { connect(bunqSecret=if(bank==Bank.BUNQ) key else "") }
        if(message.isNotEmpty()) ActionButton("Choose another bank",false) { back() }
    }

    @Composable private fun Home(d:Dashboard) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ScreenTitle("Your journal") }
            if(d.manual.isNotEmpty() || d.summaries.isNotEmpty()) VisibilityButton()
        }
        Note(flag(d.profile.region)+"  "+country(d.profile.region)+
            if(BuildConfig.DEMO) "  ·  Test accounts only" else "  ·  Offline")
        pending?.let { p ->
            Panel {
                Text(p.provider.title+" approval",fontWeight=FontWeight.Bold)
                when {
                    p.denied -> Note("Approval declined. Close this request and try again when ready.")
                    p.ready -> ActionButton("Finish connecting") { finishFlow(p) }
                    else -> Note("Approve in your browser within five minutes. If prompted, tap Open AsOf.")
                }
                TextButton({pending=null;message=""},enabled=!busy){Text(if(p.denied) "Close" else "Cancel connection")}
            }
        }
        // A flag tells the same bank name apart once a log is from another country.
        val abroad=(d.manual.map { it.details.region }+d.profile.region).distinct().size>1
        for(log in d.manual) BalancePanel {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                BankLogo(log.details.region,log.details.name)
                Text((if(abroad) flag(log.details.region)+"  " else "")+log.details.title,Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.SemiBold)
            }
            val last=log.entries.firstOrNull()
            if(last!=null) {
                BalanceAmount(log,last)
                Text(savedWhen(last.time),color=highlight,fontSize=14.sp)
                if(!concealed && log.entries.size>1) BalanceChart(log.entries,30)
            } else Text("No balance yet. Add the first one.",color=silver)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Button({
                    manualId=log.id
                    focusEntry=true
                    go(Page.MANUAL)
                },Modifier.weight(1f).heightIn(min=48.dp),enabled=!busy,
                    colors=ButtonDefaults.buttonColors(Color.White,ink),contentPadding=PaddingValues(8.dp)) {
                    Text("Add balance",fontWeight=FontWeight.SemiBold)
                }
                if(last!=null) TextButton({
                    manualId=log.id
                    go(Page.MANUAL)
                },Modifier.weight(1f),enabled=!busy,colors=ButtonDefaults.textButtonColors(contentColor=Color.White)) {
                    Text("View history")
                }
            }
        }
        for(s in d.summaries) {
            val last=s.rows.first()
            BalancePanel {
                Text(s.bank.bankName+"  ·  "+when(s.bank) { Bank.SIMPLEFIN -> "ONLINE DEMO"; Bank.DEMO -> "SIMULATED"; else -> "SANDBOX" },color=highlight,fontWeight=FontWeight.Bold)
                Text(if(concealed) "••••••" else (last.reading.currency ?: s.bank.currency)+" "+last.reading.amount(),fontSize=32.sp,color=Color.White,fontWeight=FontWeight.SemiBold)
                Text("As of "+stamp.format(Instant.ofEpochMilli(last.time)),color=silver,fontSize=14.sp)
                Text(when(s.bank) { Bank.SIMPLEFIN -> "Sample checking balance"; Bank.BUNQ -> "Available balance"; Bank.TRUELAYER,Bank.PLAID -> "Current balance"; else -> "Cleared balance" },color=Color.White)
                if(!concealed && s.rows.size>1) Trend(s.rows)
                Text(if(s.active) "Daily logging on" else "Automatic logging paused",color=highlight)
                if(s.lastIssue) Text("Last check failed. Showing the last saved balance.",color=Color.White)
                ActionButton("View history",false) {bank=s.bank;go(Page.HISTORY)}
            }
        }
        val empty=d.summaries.isEmpty() && d.manual.isEmpty()
        if(empty) BalancePanel {
            Text("Your first balance",fontSize=24.sp,fontWeight=FontWeight.SemiBold)
            Text("Choose a bank and save your balance. If your bank goes down, open AsOf to read it.",color=silver)
        }
        if(pending==null) ActionButton("Choose a bank",empty) { bankRegion=d.profile.region; go(Page.CHOOSE) }
        Note("Encrypted on this device. Times are local.")
    }
    @Composable private fun Trend(rows:List<Row>) {
        val points=rows.asReversed()
        val first=points.first().time/86400000
        val days=(points.last().time/86400000-first).coerceAtLeast(1)
        val low=points.minOf { it.reading.minor }.toDouble()
        val range=points.maxOf { it.reading.minor }.toDouble()-low
        Canvas(Modifier.fillMaxWidth().height(78.dp).padding(5.dp)) {
            var previous:Offset?=null
            var lastDay=-1L
            for(i in 0..2) {
                val y=size.height*i/2f
                drawLine(Color.White.copy(alpha=.15f),Offset(0f,y),Offset(size.width,y),1.dp.toPx())
            }
            for(row in points) {
                val index=row.time/86400000-first
                val height=if(range==0.0) .5f else ((row.reading.minor-low)/range).toFloat()
                val point=Offset(size.width*index.toFloat()/days.toFloat(),size.height*(1f-height))
                previous?.let {
                    if(lastDay+1==index) drawLine(highlight,it,point,2.5.dp.toPx(),StrokeCap.Round)
                }
                drawCircle(highlight,if(index==days) 4.dp.toPx() else 2.5.dp.toPx(),point)
                previous=point
                lastDay=index
            }
        }
        Text(points.size.toString()+" readings across "+(days+1)+" days",color=Color(0xffE4E4E4),fontSize=13.sp)
    }

    @Composable private fun VisibilityButton() {
        TextButton({
            concealed=!concealed
            display.edit().putBoolean("hidden",concealed).apply()
        },Modifier.semantics { contentDescription=if(concealed) "Show balances" else "Hide balances" },
            colors=ButtonDefaults.textButtonColors(contentColor=LocalContentColor.current)) {
            Text(if(concealed) "Show" else "Hide")
        }
    }

    @Composable private fun BalanceAmount(log:ManualLog,entry:ManualEntry) {
        Text(if(concealed) "••••••" else log.currency.currencyCode+" "+log.currency.displayAmount(entry.minor),
            fontSize=34.sp,lineHeight=40.sp,letterSpacing=(-1.2).sp,fontWeight=FontWeight.SemiBold)
        Text("As of "+stamp.format(Instant.ofEpochMilli(entry.time)),color=silver,fontSize=14.sp)
    }

    @Composable private fun BalanceChart(entries:List<ManualEntry>,days:Int) {
        val points=entries.inWindow(days)
        val low=points.minOf { it.minor }.toBigDecimal()
        val spread=(points.maxOf { it.minor }.toBigDecimal()-low).toDouble()
        val end=points.first().utcDay
        Canvas(Modifier.fillMaxWidth().height(94.dp).padding(horizontal=8.dp,vertical=10.dp).semantics {
            contentDescription="Balance trend. "+points.size+" recorded days out of "+days
        }) {
            for(i in 0..2) {
                val y=size.height*i/2f
                drawLine(Color.White.copy(alpha=.18f),Offset(0f,y),Offset(size.width,y),1.dp.toPx(),
                    pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),4.dp.toPx())))
            }
            var previous:Offset?=null
            var previousDay:Long?=null
            for(entry in points.asReversed()) {
                val fraction=if(spread==0.0) .5f else ((entry.minor.toBigDecimal()-low).toDouble()/spread).toFloat()
                val position=Offset(size.width*(1f-(end-entry.utcDay).toFloat()/(days-1)),size.height*(1f-fraction))
                if(previousDay==entry.utcDay-1) previous?.let { drawLine(Color.White,it,position,2.dp.toPx(),StrokeCap.Round) }
                if(entry.utcDay==end) drawCircle(Color.White.copy(alpha=.22f),9.dp.toPx(),position)
                drawCircle(Color.White,if(entry.utcDay==end) 4.dp.toPx() else 2.dp.toPx(),position)
                previousDay=entry.utcDay
                previous=position
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text(axisDate.format(LocalDate.ofEpochDay(end-days+1)),fontSize=12.sp,color=silver)
            Text("UTC",fontSize=12.sp,color=silver)
            Text(axisDate.format(LocalDate.ofEpochDay(end)),fontSize=12.sp,color=silver)
        }
    }

    @Composable private fun ManualHistory(log:ManualLog) {
        val details=log.details
        val currency=log.currency
        BankTitle(details.region,details.name,details.title)
        Note(flag(details.region)+"  "+country(details.region)+"  ·  Manual log")
        if(details.code.isNotEmpty()) Note(bankCode(details.region).label+"  "+details.code)
        var days by remember(log.id) { mutableIntStateOf(30) }
        val latest=log.entries.firstOrNull()
        if(latest!=null) BalancePanel {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Last saved",Modifier.weight(1f),color=silver)
                VisibilityButton()
            }
            BalanceAmount(log,latest)
            if(log.entries.size>1) {
                if(!concealed) BalanceChart(log.entries,days)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    for(period in listOf(7,14,30)) {
                        val active=days==period
                        TextButton({ days=period },Modifier.weight(1f).semantics { selected=active },
                            colors=ButtonDefaults.textButtonColors(containerColor=if(active) Color.White else Color(0xff353535),
                                contentColor=if(active) ink else Color.White)) { Text("${period}D") }
                    }
                }
            }
        }
        val request=remember { FocusRequester() }
        LaunchedEffect(log.id) {
            if(focusEntry) {
                focusEntry=false
                request.requestFocus()
            }
        }
        val focus=LocalFocusManager.current
        var value by remember(log) { mutableStateOf("") }
        val minor=currency.parseAmount(value)
        Panel {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(if(latest==null) "Add balance" else "New entry",Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=18.sp)
                if(latest==null) VisibilityButton()
            }
            OutlinedTextField(value,{if(it.length<=24) { value=it; message="" }},Modifier.fillMaxWidth().focusRequester(request),
                trailingIcon={
                    TextButton({
                        value=if(value.startsWith("-")) value.drop(1) else "-"+value
                    },enabled=!busy,modifier=Modifier.semantics { contentDescription="Change sign" }) {
                        Text("±",fontSize=22.sp)
                    }
                },
                singleLine=true,enabled=!busy,label={Text((if(BuildConfig.DEMO) "Test balance (" else "Balance (")+currency.currencyCode+")")},
                isError=value.isNotBlank() && value!="-" && minor==null,
                visualTransformation=if(concealed) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
            if(value.isNotBlank() && value!="-" && minor==null)
                Note("Enter a number without grouping and up to ${currency.defaultFractionDigits} decimal places.")
            Note("One entry per UTC day. Saving again replaces that day’s balance.")
            ActionButton("Save balance",ok=minor!=null) {
                focus.clearFocus()
                io({ local.addBalance(log.id,requireNotNull(minor)); local.dashboard() }) { updated ->
                    dashboard=updated
                    message="Balance saved on this device."
                }
            }
        }
        if(latest!=null) {
            val visible=log.entries.inWindow(days)
            val older=log.entries.drop(visible.size)
            Panel {
                Text("Recent entries · UTC",fontWeight=FontWeight.SemiBold,fontSize=18.sp)
                for(entry in visible) HistoryRow(log,entry)
                if(older.isNotEmpty()) {
                    Text("Earlier entries",fontWeight=FontWeight.SemiBold,fontSize=18.sp)
                    for(entry in older) HistoryRow(log,entry)
                }
            }
        }
        TextButton({confirm=true},enabled=!busy) { Text("Remove bank and history",color=ink,fontWeight=FontWeight.SemiBold) }
        if(confirm) Confirm("Remove ${details.title} and erase its log?") {
            update(Page.HOME) { local.removeBank(log.id) }
        }
    }

    @Composable private fun HistoryRow(log:ManualLog,entry:ManualEntry) {
        HorizontalDivider(color=Color(0xffEEEEEE))
        Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(day(entry.time),Modifier.weight(1f),fontSize=14.sp,color=muted)
            Text(if(concealed) "••••••" else log.currency.currencyCode+" "+log.currency.displayAmount(entry.minor),
                Modifier.weight(1.2f,fill=false),fontSize=16.sp,fontWeight=FontWeight.SemiBold)
        }
    }

    @Composable private fun History(s:Summary) {
        VisibilityButton()
        if(s.bank==Bank.STARLING) {
            BankTitle("GB",STARLING_BANK)
            StarlingInfo(s.rows.first().reading.account,s.identifiers)
            TextButton(::starlingManual,enabled=!busy) { Text("Log manually") }
        } else ScreenTitle(s.bank.bankName)
        Note(when(s.bank) {
            Bank.TRUELAYER -> "Mock Bank current balance from TrueLayer. Test funds only."
            Bank.PLAID -> "Simulated current balance from Plaid via AsOf’s server."
            Bank.SIMPLEFIN -> "Sample checking balance from SimpleFIN over HTTPS. Values may repeat. No real funds or bank signature."
            Bank.DEMO -> "Simulated readings. No bank was contacted."
            Bank.STARLING -> "Sandbox readings received over HTTPS. No offline signature."
            Bank.BUNQ -> "Sandbox signatures checked against the setup key. Export a reading to let someone else confirm the key with bunq. The time is unverified."
        })
        if(s.fingerprint.isNotEmpty()) Note("Setup key SHA-256  "+s.fingerprint)
        val target=s.bank
        Panel {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Log daily",Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                Switch(s.active,{on->update(Page.HISTORY) { local.daily(target,on) }},enabled=!busy)
            }
            Note("A refresh replaces today’s result. Days use UTC. Times below are local.")
            ActionButton("Refresh balance") { update(Page.HISTORY) { local.sync(target) } }
        }
        Text("Saved days  ·  "+s.rows.size,fontWeight=FontWeight.Bold)
        for(row in s.rows) Panel {
            Text(stamp.format(Instant.ofEpochMilli(row.time)),color=muted)
            Text(if(concealed) "••••••" else (when(target) { Bank.SIMPLEFIN -> "Sample  "; Bank.BUNQ -> "Available  "; Bank.TRUELAYER,Bank.PLAID -> "Current  "; else -> "Cleared  " })+(row.reading.currency ?: target.currency)+" "+row.reading.amount(),
                fontSize=20.sp,fontWeight=FontWeight.SemiBold)
            if(!concealed) row.reading.effective?.let { Note("Effective  GBP "+java.math.BigDecimal.valueOf(it,2).toPlainString()) }
            val number=row.reading.number
            // The holder and number the bank's reply gave. A sealed export shows both in full.
            if(number.isNotEmpty()) Note(listOf(row.reading.holder,if(concealed) "••"+number.takeLast(4) else number).filter { it.isNotEmpty() }.joinToString("  ·  "))
            else if(target!=Bank.DEMO && target!=Bank.SIMPLEFIN) Note("Account ending "+row.reading.account.takeLast(6))
            if(target==Bank.BUNQ) TextButton({exporting=row},enabled=!busy) { Text("Export signed balance",color=ink,fontWeight=FontWeight.SemiBold) }
            if(row.sealed) TextButton({sealing=row},enabled=!busy) { Text("Export sealed balance",color=ink,fontWeight=FontWeight.SemiBold) }
        }
        sealing?.let { row -> AlertDialog(onDismissRequest={sealing=null},title={Text("Export this sealed balance?")},text={
            Text("The file shows this balance and the bank. If the bank gave a holder name and account number, it shows both in full. The file is not encrypted.")
        },dismissButton={TextButton({sealing=null}) {Text("Cancel")}},
        confirmButton={TextButton({
            sealing=null
            io({ local.exportSeal(target,row.time) }) { bytes ->
                export=bytes
                saveExport.launch("asof-seal-"+day(row.time)+".json")
            }
        }) {Text("Choose where to save")}}) }
        exporting?.let { row -> AlertDialog(onDismissRequest={exporting=null},title={Text("Export this signed balance?")},text={
            Text("The file holds bunq’s full signed reply. It can include your name, IBAN and other account details. It also holds an installation token, which a reviewer uses to check bunq’s key. The file is not encrypted. bunq does not sign the time of the reading.")
        },dismissButton={TextButton({exporting=null}) {Text("Cancel")}},
        confirmButton={TextButton({
            exporting=null
            io({ local.exportBunq(row.time) }) { bytes ->
                export=bytes
                saveExport.launch("asof-bunq-"+day(row.time)+".json")
            }
        }) {Text("Choose where to save")}}) }
        TextButton({confirm=true},enabled=!busy) { Text("Disconnect and erase history",color=ink,fontWeight=FontWeight.SemiBold) }
        if(confirm) Confirm("Disconnect "+target.title+" and erase its log?") {
            update(Page.HOME) { local.disconnect(target) }
        }
    }
    @Composable private fun Confirm(label:String,yes:()->Unit) {
        AlertDialog(onDismissRequest={confirm=false},title={Text(label)},text={
            Text(if(BuildConfig.DEMO) "This cannot be undone. Revoke any bank authorizations separately with the provider."
                else "This permanently erases the selected data from this phone.")
        },dismissButton={TextButton({confirm=false}) {Text("Cancel")}},
        confirmButton={TextButton({confirm=false;yes()}) {Text("Erase from phone")}})
    }
}
