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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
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
private enum class Page { WELCOME, LOCKED, HOME, CHOOSE, DEMOS, APPROVE, ACCOUNTS, HISTORY, SETTINGS }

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
    private fun deviceRegion():String {
        val locales=resources.configuration.locales
        return defaultRegion(List(locales.size()) { locales[it] })
    }
    private var bank by mutableStateOf(Bank.DEMO)
    private var daily by mutableStateOf(true)
    private var message by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var confirm by mutableStateOf(false)
    // The balance beside an account is one read while signing in.
    private var choices by mutableStateOf(emptyList<Pair<Connection,Observation?>>())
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
            Page.DEMOS -> Page.CHOOSE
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
                        go(if(d.summaries.isEmpty() && pending==null) Page.CHOOSE else Page.HOME)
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
        choices=accounts.map { it to null }
        go(Page.ACCOUNTS)
    }
    private fun connect(request:StarlingRequest?=null,bunqSecret:String="") {
        require(request==null || bank==Bank.STARLING)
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
            Bank.STARLING,Bank.TRUELAYER,Bank.FINVERSE -> {
                val provider=bank
                val expected=if(provider==Bank.TRUELAYER) "auth.truelayer-sandbox.com" else "oauth-sandbox.starlingbank.com"
                val (secret,challenge)=challenges()
                val started=SystemClock.elapsedRealtime()
                val params=request?.startParams(challenge) ?: mapOf("flow" to "android-v1","challenge" to challenge)
                io({ Https.exchange(provider.prefix+"/start",params) }) { data ->
                    val url=Uri.parse(data.text("url"))
                    val state=data.text("state")
                    require(url.scheme=="https" && state.matches(Regex("[A-Za-z0-9_-]{43}")))
                    // Finverse keeps the state and return address inside its own link token.
                    if(provider==Bank.FINVERSE) require(url.encodedAuthority.orEmpty().matches(Regex("link[.][a-z]+[.]finverse[.]net")))
                    else require(url.encodedAuthority==expected && url.getQueryParameter("state")==state &&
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
        if(p.provider==Bank.FINVERSE) {
            val read={ finverseAccounts(Https.exchange("/finverse/finish",p.exchange(SystemClock.elapsedRealtime()))) }
            if(dashboard!!.summaries.any { it.bank==Bank.FINVERSE }) update(Page.HISTORY) { local.renew(Bank.FINVERSE,read()) }
            else io(read) { choices=it; go(Page.ACCOUNTS) }
            return
        }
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
                            Text("DEMO",Modifier.padding(start=8.dp)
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
                        Page.DEMOS -> Demos(dashboard!!)
                        Page.APPROVE -> Approve()
                        Page.ACCOUNTS -> {
                            ScreenTitle("Choose a test account")
                            Note("Only the selected account will be logged. Check the ending before you connect.")
                            choices.forEach { (link,first) ->
                                if(link.bank==Bank.STARLING) key(link.account) {
                                    StarlingInfo(link.account,link.identifiers,link)
                                }
                                ActionButton("Connect "+link.bank.title+"  ·  …"+link.account.takeLast(6)) {
                                    val auto=daily
                                    update(Page.HOME) { local.connect(link,auto,first=first) }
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
            Note("See your last bank balance, even when your bank’s app is down.")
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
        if(creating) Note("Test accounts only. Your screen lock protects this log. Deleting the app erases it.")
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
            val link=sandboxFor(bankRegion,pick)
            if(link==null) message="$pick isn’t connected yet. Try a test connection."
            else {
                bank=link
                daily=true
                go(if(dashboard!!.summaries.any { it.bank==link }) Page.HISTORY else Page.APPROVE)
            }
        }
        ActionButton("Test connections",false) { pickedName=""; go(Page.DEMOS) }
    }

    @Composable private fun BankTitle(region:String,name:String,label:String=name) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            BankLogo(region,name)
            ScreenTitle(label)
        }
    }

    @Composable private fun Demos(d:Dashboard) {
        ScreenTitle("Test connections")
        CountryPicker("Bank country",bankRegion,!busy) { bankRegion=it }
        val connected=d.summaries.map { it.bank }.toSet()
        fun choose(b:Bank) { bank=b; daily=true; go(Page.APPROVE) }
        val providers=localProviders(bankRegion).filterNot { it in connected }
        if(providers.isNotEmpty()) Panel {
            if(Bank.BUNQ in providers) {
                Note("EUR test account. bunq signs every balance.")
                ActionButton("Continue with bunq",false) { choose(Bank.BUNQ) }
            } else if(BuildConfig.GATEWAY.isBlank()) Note("These sandboxes are unavailable in this build.")
            else {
                val enabled=ready
                Text(country(bankRegion),fontWeight=FontWeight.SemiBold)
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
        if(bank==Bank.STARLING) return StarlingForm()
        ScreenTitle(when(bank) {
            Bank.PLAID -> PLAID_BANK
            Bank.TRUELAYER -> MOCK_BANK
            Bank.FINVERSE -> FINVERSE_BANK
            else -> "Connect "+bank.title
        })
        if(bank in listOf(Bank.PLAID,Bank.TRUELAYER,Bank.FINVERSE) && BuildConfig.GATEWAY.isBlank()) {
            Note("This sandbox is unavailable in this build.")
            return
        }
        Note(when(bank) {
            Bank.TRUELAYER -> "Choose Mock Bank in the TrueLayer sandbox. Use the public test username john and password doe. Approve account lists and balances, then return here. AsOf renews access through its server."
            Bank.PLAID -> "Create a fictional Plaid sandbox account. AsOf’s server will retrieve the current sample balance. It keeps no balance history. The currency comes from Plaid."
            Bank.FINVERSE -> "Sign in on Finverse’s page with the public test username usergood and password datagood. Never enter a real bank login. AsOf has Finverse delete its copy after each read."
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
            if(bank.daily) Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Log daily",Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                Switch(daily,{daily=it},enabled=!busy)
            }
            Note(if(!bank.daily) "Each balance needs a new sign-in, so there is no daily log."
              else if(daily) "Checks run in the background when Android allows. Missed days stay blank."
              else "Only check when I tap refresh.")
        }
        ActionButton(when(bank) {
            Bank.PLAID -> "Fetch Plaid balance"
            Bank.TRUELAYER -> "Open Mock Bank"
            Bank.FINVERSE -> "Sign in at Finverse"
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
            if(d.summaries.isNotEmpty()) VisibilityButton()
        }
        Note(flag(d.profile.region)+"  "+country(d.profile.region)+"  ·  Test accounts only")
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
        for(s in d.summaries) {
            val last=s.rows.first()
            BalancePanel {
                Text(s.bank.bankName+"  ·  "+when(s.bank) { Bank.SIMPLEFIN -> "ONLINE DEMO"; Bank.DEMO -> "SIMULATED"; else -> "SANDBOX" },color=highlight,fontWeight=FontWeight.Bold)
                Text(if(concealed) "••••••" else (last.reading.currency ?: s.bank.currency)+" "+last.reading.amount(),fontSize=32.sp,color=Color.White,fontWeight=FontWeight.SemiBold)
                Text("As of "+stamp.format(Instant.ofEpochMilli(last.time)),color=silver,fontSize=14.sp)
                Text(when(s.bank) { Bank.SIMPLEFIN -> "Sample checking balance"; Bank.BUNQ -> "Available balance"; Bank.TRUELAYER,Bank.PLAID,Bank.FINVERSE -> "Current balance"; else -> "Cleared balance" },color=Color.White)
                if(!concealed && s.rows.size>1) BalanceChart(s.rows,30)
                Text(if(!s.bank.daily) "Sign in to refresh" else if(s.active) "Daily logging on" else "Automatic logging paused",color=highlight)
                if(s.lastIssue) Text("Last check failed. Showing the last saved balance.",color=Color.White)
                ActionButton("View history",false) {bank=s.bank;go(Page.HISTORY)}
            }
        }
        val empty=d.summaries.isEmpty()
        if(empty) BalancePanel {
            Text("Your first balance",fontSize=24.sp,fontWeight=FontWeight.SemiBold)
            Text("Connect a bank to save your balance. If the bank goes down, open AsOf to read it.",color=silver)
        }
        if(pending==null) ActionButton("Choose a bank",empty) { bankRegion=d.profile.region; go(Page.CHOOSE) }
        Note("Encrypted on this device. Times are local.")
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

    @Composable private fun BalanceChart(entries:List<Row>,days:Int) {
        val points=entries.inWindow(days)
        val low=points.minOf { it.reading.minor }.toBigDecimal()
        val spread=(points.maxOf { it.reading.minor }.toBigDecimal()-low).toDouble()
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
                val fraction=if(spread==0.0) .5f else ((entry.reading.minor.toBigDecimal()-low).toDouble()/spread).toFloat()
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

    @Composable private fun History(s:Summary) {
        VisibilityButton()
        if(s.bank==Bank.STARLING) {
            BankTitle("GB",STARLING_BANK)
            StarlingInfo(s.rows.first().reading.account,s.identifiers)
        } else ScreenTitle(s.bank.bankName)
        Note(when(s.bank) {
            Bank.TRUELAYER -> "Mock Bank current balance from TrueLayer. Test funds only."
            Bank.PLAID -> "Simulated current balance from Plaid via AsOf’s server."
            Bank.FINVERSE -> "Test balance from Finverse via AsOf’s server. No bank signature."
            Bank.SIMPLEFIN -> "Sample checking balance from SimpleFIN over HTTPS. Values may repeat. No real funds or bank signature."
            Bank.DEMO -> "Simulated readings. No bank was contacted."
            Bank.STARLING -> "Sandbox readings received over HTTPS. No offline signature."
            Bank.BUNQ -> "Sandbox signatures checked against the setup key. Export a reading to let someone else confirm the key with bunq. The time is unverified."
        })
        if(s.fingerprint.isNotEmpty()) Note("Setup key SHA-256  "+s.fingerprint)
        val target=s.bank
        Panel {
            if(target.daily) Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Log daily",Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                Switch(s.active,{on->update(Page.HISTORY) { local.daily(target,on) }},enabled=!busy)
            }
            Note("A refresh replaces today’s result. Days use UTC. Times below are local.")
            if(target.daily) ActionButton("Refresh balance") { update(Page.HISTORY) { local.sync(target) } }
            else ActionButton("Sign in to refresh") { bank=target; connect() }
        }
        Text("Saved days  ·  "+s.rows.size,fontWeight=FontWeight.Bold)
        for(row in s.rows) Panel {
            Text(stamp.format(Instant.ofEpochMilli(row.time)),color=muted)
            Text(if(concealed) "••••••" else (when(target) { Bank.SIMPLEFIN -> "Sample  "; Bank.BUNQ -> "Available  "; Bank.TRUELAYER,Bank.PLAID,Bank.FINVERSE -> "Current  "; else -> "Cleared  " })+(row.reading.currency ?: target.currency)+" "+row.reading.amount(),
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
            Text("This cannot be undone. Revoke any bank authorizations separately with the provider.")
        },dismissButton={TextButton({confirm=false}) {Text("Cancel")}},
        confirmButton={TextButton({confirm=false;yes()}) {Text("Erase from phone")}})
    }
}
