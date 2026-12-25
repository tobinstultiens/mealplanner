package dev.tobins.mealplanner.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import coil3.compose.LocalPlatformContext
import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.recipes.pasted.PastedRecipe
import dev.tobins.mealplanner.app.accounts.SHOPS_CHANGES
import dev.tobins.mealplanner.app.accounts.LoginExchange
import dev.tobins.mealplanner.app.accounts.LoginLauncher
import dev.tobins.mealplanner.app.accounts.LoginProgress
import dev.tobins.mealplanner.app.accounts.LoginScreen
import dev.tobins.mealplanner.app.accounts.ProfileScreen
import dev.tobins.mealplanner.app.accounts.ServerSettingsScreen
import dev.tobins.mealplanner.app.accounts.loggedOut
import dev.tobins.mealplanner.app.accounts.session
import dev.tobins.mealplanner.app.ingredients.CompareScreen
import dev.tobins.mealplanner.app.ingredients.CompareState
import dev.tobins.mealplanner.app.ingredients.CompareUse
import dev.tobins.mealplanner.app.ingredients.ScanAlternativesScreen
import dev.tobins.mealplanner.app.recipes.LocalRecipeImages
import dev.tobins.mealplanner.app.recipes.PasteRecipeScreen
import dev.tobins.mealplanner.app.recipes.AnswersOpened
import dev.tobins.mealplanner.app.recipes.AskAssistantScreen
import dev.tobins.mealplanner.app.recipes.RecipeDraft
import dev.tobins.mealplanner.app.recipes.RecipeEditorScreen
import dev.tobins.mealplanner.app.recipes.RecipeImages
import dev.tobins.mealplanner.app.recipes.RecipePageScreen
import dev.tobins.mealplanner.app.recipes.RecipeUndoOffer
import dev.tobins.mealplanner.app.recipes.rememberRecipeUndo
import dev.tobins.mealplanner.app.recipes.RecipesPart
import dev.tobins.mealplanner.app.recipes.RecipesTab
import dev.tobins.mealplanner.app.recipes.RecipesMsg
import dev.tobins.mealplanner.app.shopping.RowComparison
import dev.tobins.mealplanner.app.shopping.ShoppingCache
import dev.tobins.mealplanner.app.shopping.ShoppingMsg
import dev.tobins.mealplanner.app.shopping.ShoppingScreen
import dev.tobins.mealplanner.app.shopping.ShoppingSession
import dev.tobins.mealplanner.app.shopping.shoppingServer
import dev.tobins.mealplanner.app.tracking.DiaryScreen
import dev.tobins.mealplanner.app.tracking.HealthWeightImport
import dev.tobins.mealplanner.app.tracking.ProgressScreen
import dev.tobins.mealplanner.app.tracking.ScannerState
import dev.tobins.mealplanner.app.tracking.Shortcut
import dev.tobins.mealplanner.app.tracking.ShortcutScreen
import dev.tobins.mealplanner.app.tracking.progressServer
import dev.tobins.mealplanner.app.tracking.TrackingMsg
import dev.tobins.mealplanner.app.ui.OverlayHost
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.ChangeQueues
import dev.tobins.mealplanner.app.ui.LocalChangeQueues
import dev.tobins.mealplanner.app.ui.LocalUnsavedWork
import dev.tobins.mealplanner.app.ui.UnsavedWork
import dev.tobins.mealplanner.app.ui.LocalOpenServerSettings
import dev.tobins.mealplanner.app.ui.MealPlannerTheme
import dev.tobins.mealplanner.app.ui.focusRing
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.reasonOf
import dev.tobins.mealplanner.app.ui.sentence
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.ui.AppNavigationBar
import dev.tobins.mealplanner.app.ui.AppNavigationBarItem

/**
 * Root of the app: four tabs (Diary, Recipes, Shopping, Progress) and the
 * screens opened from them. [defaults] are the server settings built into the app,
 * used until the user saves their own in [storage].
 */
@Composable
fun App(
    defaults: ServerSettings,
    storage: SettingsStorage,
    launcher: LoginLauncher,
    /** The login under way, kept by the platform longer than this screen; it hands it the redirects back from the login page. */
    logins: LoginExchange,
    updater: UpdateInstaller? = null,
    /** Where the open screen is kept between reloads (the browser's address); none on Android. */
    routes: RouteStore = NoRoutes,
    /**
     * Whether [defaults] is the server this build is made for (the web client's own address, a release
     * built with one), which the login may use without asking; false where it is only a suggestion.
     */
    defaultsBuiltIn: Boolean = true,
    /** Screens asked for from outside the app, by a tapped notification (Android); none on the web. */
    openings: Openings? = null,
    /** Whether the system lets the app post notifications, for the Notifications card; null where the app posts none (the web). */
    notificationAccess: NotificationAccess? = null,
    /** Health Connect, for the weighings a smart scale put there (Android); null where there is none (the web). */
    healthWeightSource: HealthWeightSource? = null,
) {
    var settings by remember { mutableStateOf(storage.serverSettings(defaults)) }
    val serverKnown = remember(settings) { (defaultsBuiltIn || storage.hasSavedServer()) && settings.isAddress() }
    var session by remember { mutableStateOf(storage.session()) }
    var account by remember { mutableStateOf<Me?>(null) }
    var loginError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var theme by remember { mutableStateOf(storage.themeMode()) }
    var language by remember { mutableStateOf(storage.appLanguage()) }
    // Changing the language in Settings applies at once: everything below reads its texts from here.
    val strings = remember(language) { Strings.of(language, deviceLocaleTag()) }
    SideEffect { Strings.current = strings }
    var systemColors by remember { mutableStateOf(storage.systemColors()) }
    val platformContext = LocalPlatformContext.current
    // One loader for the whole app so its caches are shared. With product pictures off the rows get none and
    // show their letter; recipe photos come from our own server and are loaded either way.
    val imageLoader = remember { pictureLoader(platformContext) }
    DisposableEffect(imageLoader) { onDispose { imageLoader.shutdown() } }
    val recipeImages = remember(settings, imageLoader, storage) { RecipeImages(imageLoader, settings.url, { storage.session()?.accessToken }) }
    // A newer release found on start; "Later" hides it until the next start.
    var update by remember { mutableStateOf<AppUpdate?>(null) }
    LaunchedEffect(updater) {
        if (updater != null) update = runCatching { AppUpdates.check(updater.currentVersion) }.getOrNull()
    }
    // Renewed tokens go to storage only: the client keeps using them, and the screens don't reload.
    // When renewing ended the session (see Login.refresh for when it does), the app asks to log in again.
    // A login the server refuses (not in its group, issue 314) ends the session the same way, saying why.
    val api = remember(settings, session) {
        ApiClient(settings, session, loginRefused = { refused, reason -> if (logins.loginRefused(refused, reason)) session = null }) { refused ->
            logins.renew(settings.url, refused) ?: run {
                // Whoever logs in next may be someone else: what was the account's goes, as on logging out.
                // The shopping session of this client is closed when the client is replaced; until then
                // its requests fail for want of a login, and one answered anyway stores nothing, as its
                // cache was made before the clear (ShoppingCache).
                if (storage.session() == null) {
                    storage.logOut()
                    session = null
                }
                null
            }
        }
    }
    // The shopping list's state lives as long as the client, so one login: leaving the Shopping
    // screen cancels none of its requests, and the next account starts with a session of its own.
    val shopping = remember(api, storage) { ShoppingSession(scope, api.shoppingServer(), ShoppingCache(storage)) }
    DisposableEffect(shopping) { onDispose { shopping.close() } }
    // The list keeps itself current only while the app is in front; on start and on coming back
    // it sends what was ticked offline and fetches the list, also before the Shopping tab is opened.
    // Told the moment the app goes behind or comes back, also in a browser tab that draws nothing while
    // hidden. The first time at once, as before the Shopping screen's own effect resumes the list.
    val front = rememberAppFront()
    val loggedIn = session != null
    DisposableEffect(shopping, front, loggedIn) {
        val following = scope.launch(start = CoroutineStart.UNDISPATCHED) { shopping.follow(front, loggedIn) }
        onDispose { following.cancel() }
    }

    // The weighings Health Connect holds are brought in when the app is opened and when it comes back to the front, while the
    // switch is on and Health Connect allows it; Progress asks for its log again when one was added.
    val healthWeights = remember(healthWeightSource, storage) { healthWeightSource?.let { HealthWeightSettings(storage, it) } }
    var weighingsImported by remember(api) { mutableIntStateOf(0) }
    if (healthWeights != null) {
        val access by healthWeights.source.access.collectAsState()
        val importing = loggedIn && healthWeights.status(access) == HealthWeightStatus.On
        LaunchedEffect(api, importing, front.returns) {
            if (importing && HealthWeightImport(healthWeights, api.progressServer()).run() > 0) weighingsImported++
        }
    }

    /** Logs out; the shopping requests still going stop first, so nothing of the account is written back afterwards. */
    fun endSession() {
        shopping.close()
        logins.logOut()
        session = null
    }
    // What the app itself asks of the server, apart from the screens': who is logged in, the stores.
    val appServer = remember(api) { api.appServer() }
    val app = remember(appServer, storage) { AppState(appServer, storage) }
    val accountShops = remember(app) { app.accountShops() }
    DisposableEffect(appServer) { onDispose { appServer.close() } }

    // What a tapped notification asked for when it started the app; else what was open when the page was loaded (a reload
    // or a shared link); the diary where nothing says.
    val opened = remember { openings?.take() }
    val start = remember { (opened ?: parseRoute(routes.read())).openScreens() }
    // Saved by its address, so that a tab an installed app saved and this one no longer has (the Plan) comes back as the diary.
    var tab by rememberSaveable(stateSaver = Tab.Saver) { mutableStateOf(start.tab) }
    var openRecipeId by rememberSaveable { mutableStateOf(start.recipeId) }
    // Null: no editor open. -1: a new recipe. Otherwise the id of the recipe being edited.
    var editing by rememberSaveable { mutableStateOf(start.editing) }
    // "Paste a recipe" (issue 536) is open, in front of the Recipes tab.
    var pasting by rememberSaveable { mutableStateOf(start.pasting) }
    // "Ask Claude or ChatGPT" (issue 539) is open, in front of the Recipes tab; and the answers it opened, by their hashes, so
    // that a copied answer opens once also over a later request.
    var asking by rememberSaveable { mutableStateOf(start.asking) }
    // The comparison of the stores' products (issue 680) is open, in front of the Shopping tab.
    var comparing by rememberSaveable { mutableStateOf(start.comparing) }
    // The row of the shopping list it was opened from (issue 683), whose food a product is put on; none when opened by itself.
    var comparingRow by rememberSaveable(stateSaver = RowComparison.Saver) { mutableStateOf(start.comparingRow) }
    // The scan in the shop (issue 709) is open, in front of the Shopping tab.
    var scanning by rememberSaveable { mutableStateOf(start.scanning) }
    val answersOpened = rememberSaveable(saver = AnswersOpened.Saver) { AnswersOpened() }
    // The recipe a new editor starts filled with (openPasted); only read when the editor is made, which then keeps it itself,
    // so it need not outlive the activity.
    var pastedRecipe by remember { mutableStateOf<PastedRecipe?>(null) }
    // Likewise a copy of one of the account's recipes (openCopied).
    var copiedRecipe by remember { mutableStateOf<RecipeDraft?>(null) }
    // The part of the Recipes tab shown (issue 533), saved by its name as the tab is.
    var recipesPart by rememberSaveable(stateSaver = RecipesPart.Saver) { mutableStateOf(start.recipesPart) }
    // The bar with "Undo" after a recipe's page duplicated or deleted it (issue 535), shown where that led.
    val recipeUndo = rememberRecipeUndo()
    var profileOpen by rememberSaveable { mutableStateOf(start.profile) }
    // Without a login the login screen is in front instead; a link on it opens the settings.
    var serverOpen by rememberSaveable { mutableStateOf(start.settings && session != null) }
    // A shortcut on the app's icon (issue 526): the scanner or Log food for today, over the diary, which shows when it is left.
    var shortcut by rememberSaveable(stateSaver = Shortcut.Saver) { mutableStateOf<Shortcut?>(null) }
    // What a scan from the shortcut logged, for the diary to show its bar with "Undo".
    var scannedByShortcut by remember { mutableStateOf<ScannerState.Logged?>(null) }
    // Whether the screen in front holds typing not saved, for a shortcut to keep it.
    val unsaved = remember { UnsavedWork() }
    var shortcutWaiting by remember { mutableStateOf(openings?.takeShortcut()) }
    // What each screen keeps in its remembered state (scroll, search, the week or day looked at) outlives the
    // screen being drawn: a screen covered by another (a tab by a recipe, a recipe by its editor) is saved
    // under its key and restored when it is drawn again, also after Android re-created the activity.
    val screenStates = rememberSaveableStateHolder()
    // What the screens loaded last: made with the client, so it never outlives a login.
    val screenMemory = remember(api) { ScreenMemory() }
    // The changes the diary and a recipe's page send: made with the client, they outlive the screen they were made on, so
    // leaving it right after a tap drops nothing (issue 433), and end with the client.
    val changeQueues = remember(api) { ChangeQueues(scope) }
    // As Android makes the activity again, the change on its way ends and the screen made again waits for it; otherwise the
    // client is going, and so does all of it.
    val recreating = rememberRecreation()
    DisposableEffect(changeQueues) { onDispose { if (recreating()) changeQueues.release() else changeQueues.close() } }
    // On start, so a device's choice of stores from before they were an account setting reaches
    // the server even before the shopping list is opened; behind a choice still on its way as Android made the activity again.
    LaunchedEffect(accountShops) { if (session != null) load { changeQueues.of(SHOPS_CHANGES).afterThoseMade { accountShops.sync() } } }
    // A screen that was closed (as opposed to covered) forgets its state: opening it again starts afresh.
    val openKeys = buildSet {
        editing?.let { add("editor:$it") }
        if (pasting) add("paste")
        if (asking) add("ask")
        // A row's comparison starts at its own word, so it is a screen of its own and not the one opened by itself.
        if (comparing) add(comparingRow?.let { "compare:i${it.ingredientId}" } ?: "compare")
        if (scanning) add("scan")
        openRecipeId?.let { add("recipe:$it") }
        if (profileOpen) add("profile")
    }
    var previousKeys by remember { mutableStateOf(openKeys) }
    LaunchedEffect(openKeys) {
        (previousKeys - openKeys).forEach(screenStates::removeState)
        previousKeys = openKeys
    }
    // Whoever logs in next may be someone else: once logged out, no screen keeps the place it had for the account before.
    // The login screen keeps what was typed in it. Only on logging out, not on a start without a login, which may be an
    // address the login comes before.
    var wasLoggedIn by remember { mutableStateOf(loggedIn) }
    LaunchedEffect(loggedIn) {
        if (wasLoggedIn && !loggedIn) {
            (Tab.entries.map { "tab:${it.slug}" } + openKeys).forEach(screenStates::removeState)
            // The next account starts on the first tab, not on the one the last left.
            tab = Tab.entries.first()
            recipesPart = RecipesPart.WEEK
            shortcut = null
        }
        wasLoggedIn = loggedIn
    }
    // The address follows the open screen, so that a reload comes back to it.
    val open = OpenScreens(tab, openRecipeId, editing, profileOpen, serverOpen, recipesPart, pasting, asking, comparing, comparingRow, scanning)

    /**
     * Opens the editor on a new recipe filled from [recipe] and not saved (issue 536), in place of the paste screen: what
     * "Read it" does, and the way in for any other place a recipe is read from (an answer found on the clipboard, issue 539).
     */
    fun openPasted(recipe: PastedRecipe) {
        pastedRecipe = recipe
        copiedRecipe = null
        pasting = false
        asking = false
        editing = -1
    }

    /** Opens the editor on a new recipe filled from [copy], one of the account's, and not saved ("Copy one of mine", issue 577). */
    fun openCopied(copy: RecipeDraft) {
        copiedRecipe = copy
        pastedRecipe = null
        editing = -1
    }

    /** Opens the editor on an empty new recipe: "Type it", and "Type it instead" in place of the paste screen. */
    fun openEmptyEditor() {
        pastedRecipe = null
        copiedRecipe = null
        pasting = false
        editing = -1
    }

    /** Closes the editor; a recipe it was filled with is not used again. */
    fun closeEditor() {
        pastedRecipe = null
        copiedRecipe = null
        editing = null
    }

    /** Makes [now] what is open. */
    fun show(now: OpenScreens) {
        tab = now.tab
        openRecipeId = now.recipeId
        editing = now.editing
        pasting = now.pasting
        asking = now.asking
        comparing = now.comparing
        comparingRow = now.comparingRow
        scanning = now.scanning
        profileOpen = now.profile
        serverOpen = now.settings
        recipesPart = now.recipesPart
        if (now.editing == null) { pastedRecipe = null; copiedRecipe = null }
    }

    /**
     * Opens what an address typed into the open page or a tapped notification asks for, keeping what holds unsaved typing
     * (see [OpenScreens.opening]). The collectors below run on from the composition that started them, so this reads what
     * is open when it is called, not the [open] of that composition (a form opened after the start would not be there).
     */
    fun openFromOutside(route: Route): OpenScreens =
        OpenScreens(tab, openRecipeId, editing, profileOpen, serverOpen, recipesPart, pasting, asking, comparing, comparingRow, scanning)
            .opening(route.openScreens(), keepTyping = unsaved.dirty).also(::show)

    LaunchedEffect(openings) {
        // The one taken at the start is applied once more: where Android restored the screens' saved state (its process was
        // killed with the task in Recents), that state, not [start], says what is open.
        opened?.let(::openFromOutside)
        openings?.requests?.collect(::openFromOutside)
    }
    // Asked before the login, a shortcut waits in memory only (so a login given up opens nothing later) and opens once logged in.
    LaunchedEffect(openings) { openings?.shortcutRequests?.collect { shortcutWaiting = it } }
    LaunchedEffect(shortcutWaiting, loggedIn) {
        val asked = shortcutWaiting ?: return@LaunchedEffect
        if (!loggedIn) return@LaunchedEffect
        shortcutWaiting = null
        // One already open was opened over what was there then; a press while it is open starts it afresh and changes nothing else.
        if (shortcut == null) show(open.backToTheDiary(keepTyping = unsaved.dirty))
        shortcut = asked
    }
    // The diary's own scanner, Log food and day are closed with it: a shortcut starts afresh, and leaving it shows the diary,
    // not what was open over the diary before. The tab saved its state as it left the screen, which is why this follows it.
    LaunchedEffect(shortcut) { if (shortcut != null) screenStates.removeState("tab:${Tab.TODAY.slug}") }
    LaunchedEffect(open, session != null) { addressFor(open, loggedIn = session != null)?.let(routes::write) }
    // A new address typed or pasted into the open page: open it (what holds typing stays in front), then show the address
    // of what is open, which differs where that stayed. Without a login the address is left alone, and what it asks for is
    // shown again once the login is done.
    val followAddress = rememberUpdatedState { hash: String ->
        if (session != null) addressFor(openFromOutside(parseRoute(hash)), loggedIn = true)?.let(routes::write)
    }
    DisposableEffect(routes) { onDispose(routes.watch { followAddress.value(it) }) }
    // A login made in another tab of the browser is the login of this one too.
    DisposableEffect(storage) { onDispose(storage.watch { if (session == null) session = storage.session() }) }

    // What came of the login page's answer, whether it came while this screen or an earlier one was there.
    val progress by logins.progress.collectAsState()
    // The app coming back to the front with no login and no answer of the login page on its way: the login was given up (its
    // page closed, or the app left and returned), so what waited for it is no longer asked for.
    LaunchedEffect(front.returns) {
        if (front.returns > 0 && session == null && (progress == LoginProgress.Idle || progress is LoginProgress.Failed)) shortcutWaiting = null
    }
    LaunchedEffect(progress) {
        val done = progress as? LoginProgress.Done ?: return@LaunchedEffect
        loginError = null
        session = storage.session()
        serverOpen = false
        logins.acknowledge(done)
    }
    var startingLogin by remember { mutableStateOf(false) }

    fun startLogin(server: ServerSettings) {
        loginError = null
        scope.launch {
            startingLogin = true
            // No page when the login was called off meanwhile (another server saved, or logged out).
            runCatching { logins.start(server.url, launcher.redirectUri(server.url))?.let(launcher::open) }
                .onFailure { loginError = sentence(strings(AppMsg.LOGIN_START_FAILED, reasonOf(it))) }
            startingLogin = false
        }
    }
    val loggingIn = startingLogin || progress == LoginProgress.Exchanging

    /** A login at a server the user typed or saved: kept as their choice, as the settings do. */
    fun logInAt(server: ServerSettings) {
        storage.saveServerSettings(server)
        settings = server
        startLogin(server)
    }
    // Logged out: straight to the login page, once per logged-out state (see LoginExchange.claimAutoOpen).
    LaunchedEffect(session == null) {
        if (session == null && logins.claimAutoOpen(serverKnown)) startLogin(settings)
    }
    val shownLoginError = loginError ?: (progress as? LoginProgress.Failed)?.message
    LaunchedEffect(api) {
        account = app.account(loggedIn = session != null)
    }

    // NEVO must be credited wherever its values are shown.
    var nutritionSource by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(api) {
        nutritionSource = app.nutritionSource()
    }

    val dark = when (theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    SystemBars(dark)
    CompositionLocalProvider(
        LocalStrings provides strings,
        LocalRecipeImages provides recipeImages,
        LocalScreenMemory provides screenMemory,
        LocalChangeQueues provides changeQueues,
        LocalUnsavedWork provides unsaved,
    ) {
    MealPlannerTheme(dark, systemColors) {
      // On a wide browser window the app keeps a phone-like column in the middle.
      Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).focusRing(), contentAlignment = Alignment.TopCenter) {
       Box(Modifier.widthIn(max = ContentColumnWidthDp.dp).fillMaxSize()) {
        // Any error message can offer the server settings, since a wrong address is the usual cause.
        update?.let { found ->
            if (updater != null) {
                UpdateDialog(
                    found, updater.currentVersion,
                    onUpdate = {
                        updater.install(found)
                        update = null
                    },
                    onLater = { update = null },
                )
            }
        }
        CompositionLocalProvider(LocalOpenServerSettings provides { serverOpen = true }) {
            if (serverOpen) {
                BackHandler(enabled = true) { serverOpen = false }
                ServerSettingsScreen(
                    current = settings,
                    account = account?.let { it.displayName ?: it.username ?: strings(AppMsg.YOUR_ACCOUNT) }?.takeIf { session != null },
                    loggedIn = session != null,
                    loginError = shownLoginError,
                    loggingIn = loggingIn,
                    onLogin = ::logInAt,
                    onLogout = {
                        endSession()
                        serverOpen = false
                    },
                    updater = updater,
                    theme = theme,
                    onTheme = {
                        storage.saveThemeMode(it)
                        theme = it
                    },
                    language = language,
                    onLanguage = {
                        storage.saveAppLanguage(it)
                        language = it
                    },
                    systemColors = systemColors,
                    onSystemColors = {
                        storage.saveSystemColors(it)
                        systemColors = it
                    },
                    accountShops = accountShops,
                    onSave = {
                        // Another server has its own accounts: the session doesn't carry over, nor does a
                        // login under way, which belongs to the old one.
                        if (it.url != settings.url) endSession()
                        storage.saveServerSettings(it)
                        settings = it
                        serverOpen = false
                    },
                    onBack = { serverOpen = false },
                    notifications = notificationAccess?.let { NotificationSettings(storage, it) },
                    healthWeights = healthWeights,
                    exclusions = shopping.exclusions,
                )
                return@CompositionLocalProvider
            }
            if (session == null) {
                // Kept while the settings are in front, so that an address typed here is still there after them.
                screenStates.SaveableStateProvider("login") {
                    LoginScreen(
                        server = settings,
                        serverKnown = serverKnown,
                        reason = storage.loggedOut(),
                        error = shownLoginError,
                        busy = loggingIn,
                        // A known server is not saved: that would pin a built-in address a later release may change.
                        onLogin = { if (serverKnown) startLogin(it) else logInAt(it) },
                        onOpenSettings = { serverOpen = true },
                    )
                }
                return@CompositionLocalProvider
            }
            // A new server means new data: every screen below starts over.
            key(settings) {
              // What a screen shows over everything (the amount sheet with its dimming) is drawn above the bottom bar too.
              OverlayHost {
                val recipeId = openRecipeId
                val editingId = editing
                when {
                    shortcut != null -> shortcut?.let { key(it) { ShortcutScreen(api, it, onClose = { shortcut = null; scannedByShortcut = it }) } }
                    editingId != null -> screenStates.SaveableStateProvider("editor:$editingId") {
                        RecipeEditorScreen(
                            api = api,
                            recipeId = editingId.takeIf { it >= 0 },
                            onDone = { savedId ->
                                closeEditor()
                                openRecipeId = savedId
                            },
                            onCancel = ::closeEditor,
                            pasted = pastedRecipe.takeIf { editingId < 0 },
                            copied = copiedRecipe.takeIf { editingId < 0 },
                        )
                    }
                    pasting -> screenStates.SaveableStateProvider("paste") {
                        PasteRecipeScreen(api, onRead = ::openPasted, onTypeInstead = ::openEmptyEditor, onClose = { pasting = false })
                    }
                    asking -> screenStates.SaveableStateProvider("ask") {
                        AskAssistantScreen(api, answersOpened, storage, onFound = ::openPasted, onClose = { asking = false })
                    }
                    comparing -> {
                        val row = comparingRow
                        fun close() {
                            comparing = false
                            comparingRow = null
                        }
                        if (row == null) {
                            // Opened by itself: "To the shopping list" puts the product on this week's list as an own item, by its
                            // name (issue 709), and goes back to the list, which shows it once the server has it.
                            screenStates.SaveableStateProvider("compare") {
                                CompareScreen(api, onBack = ::close, use = ownItemUse(shopping, ::close))
                            }
                        } else {
                            // Opened from a row: the word the night's fetch asks for its food, and "To the shopping list", which
                            // takes the product for the food and goes back to the list, where the row shows it once the server answered.
                            screenStates.SaveableStateProvider("compare:i${row.ingredientId}") {
                                CompareScreen(
                                    api, onBack = ::close, start = CompareState.Place(typed = row.word, word = row.word),
                                    use = CompareUse(ShoppingMsg.TO_THE_LIST, countedOnly = false) { product, _ ->
                                        product.store?.let { store -> shopping.chooseProduct(row.ingredientId, store, product.id) }
                                        close()
                                    },
                                )
                            }
                        }
                    }
                    // The scan in the shop (issue 709): "To the shopping list" as from the comparison opened by itself.
                    scanning -> screenStates.SaveableStateProvider("scan") {
                        ScanAlternativesScreen(api, onBack = { scanning = false }, use = ownItemUse(shopping) { scanning = false })
                    }
                    profileOpen -> screenStates.SaveableStateProvider("profile") {
                        ProfileScreen(api, onBack = { profileOpen = false })
                    }
                    recipeId != null -> screenStates.SaveableStateProvider("recipe:$recipeId") {
                        BackHandler(enabled = true) { openRecipeId = null }
                        RecipePageScreen(
                            api, recipeId, nutritionSource,
                            onBack = { openRecipeId = null },
                            onEdit = { editing = recipeId },
                            onOpen = { openRecipeId = it },
                            onDeleted = { deleted ->
                                openRecipeId = null
                                tab = Tab.RECIPES
                                recipesPart = RecipesPart.MINE
                                recipeUndo.offer(RecipeUndoOffer.Deleted(deleted.recipeId, deleted.title))
                            },
                            undo = recipeUndo,
                        )
                    }
                    else -> Scaffold(
                        bottomBar = {
                            AppNavigationBar {
                                Tab.bar.forEach { entry ->
                                    AppNavigationBarItem(
                                        selected = tab == entry,
                                        onClick = { tab = entry },
                                        icon = { Icon(if (tab == entry) entry.selectedIcon else entry.icon, contentDescription = null) },
                                        label = { NavigationLabel(strings(entry.label)) },
                                    )
                                }
                            }
                        },
                    ) { padding ->
                        // Only the bottom inset is consumed: the bottom bar already covers the
                        // navigation area, while each screen's own top bar still has to clear the status bar.
                        val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
                        Box(Modifier.padding(bottom).consumeWindowInsets(bottom)) {
                            // Each tab keeps its own place while another tab or a screen opened from it is in front.
                            screenStates.SaveableStateProvider("tab:${tab.slug}") {
                              when (tab) {
                                Tab.TODAY -> DiaryScreen(
                                    api,
                                    scanned = scannedByShortcut,
                                    onScannedTaken = { scannedByShortcut = null },
                                    onOpenRecipe = { openRecipeId = it },
                                    onOpenRecipes = { tab = Tab.RECIPES; recipesPart = RecipesPart.WEEK },
                                )
                                Tab.SHOPPING -> ShoppingScreen(
                                    shopping,
                                    onCompare = { comparing = true; comparingRow = null },
                                    onCompareRow = { comparing = true; comparingRow = it },
                                    onScan = { scanning = true },
                                )
                                Tab.RECIPES -> RecipesTab(
                                    api,
                                    shops = accountShops.stores,
                                    part = recipesPart,
                                    onPart = { recipesPart = it },
                                    onOpen = { openRecipeId = it },
                                    onOpenFromBank = { openRecipeId = it },
                                    onNewRecipe = ::openEmptyEditor,
                                    onPasteRecipe = { pasting = true },
                                    onCopied = ::openCopied,
                                    undo = recipeUndo,
                                    onOpenShopping = { tab = Tab.SHOPPING },
                                    onAskAssistant = { asking = true },
                                )
                                Tab.PROGRESS -> ProgressScreen(
                                    api,
                                    weighingsImported = weighingsImported,
                                    onOpenProfile = { profileOpen = true },
                                    onOpenServer = { serverOpen = true },
                                )
                              }
                            }
                        }
                    }
                }
              }
            }
        }
       }
      }
    }
    }
}

/** The tabs of the bottom bar, in the order it shows them; the icon is filled in for the one that is open (the diary's has no filled form). */
enum class Tab(val slug: String, val label: Msg, val icon: ImageVector, val selectedIcon: ImageVector) {
    /** The diary, the app's home; its address stays `today`, as links to it were made. */
    TODAY("today", TrackingMsg.TAB_DIARY, AppIcons.Diary, AppIcons.Diary),
    RECIPES("recipes", RecipesMsg.TAB_RECIPES, AppIcons.Recipes, AppIcons.RecipesFilled),
    SHOPPING("shopping", AppMsg.TAB_SHOPPING, AppIcons.Shopping, AppIcons.ShoppingFilled),
    PROGRESS("progress", TrackingMsg.TAB_PROGRESS, AppIcons.Progress, AppIcons.ProgressFilled);

    companion object {
        /** The tabs of the bottom bar, in the order it shows them. */
        val bar: List<Tab> = entries

        /** The tab of [slug]; the diary for one this app does not have, such as the Plan's `plan` that an older app saved (issue 478). */
        fun of(slug: String): Tab = entries.firstOrNull { it.slug == slug } ?: TODAY

        /** Keeps the open tab in the saved instance state by its slug, so that a tab saved before and gone since comes back as the diary. */
        val Saver: Saver<Tab, String> = Saver(save = { it.slug }, restore = { of(it) })
    }
}

/**
 * A bottom bar label on one line (wrapping would make the bar taller on some tabs only). Four
 * labels share the width, so the label grows with the user's font size only up to
 * [MaxLabelFontScale]; beyond that the icon and the rest of the app still follow the setting.
 */
@Composable
private fun NavigationLabel(text: String) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = minOf(density.fontScale, MaxLabelFontScale))) {
        // All four share one size, a little under the theme's, and without letter spacing, so the longest word ("Boodschappen") fits its tab whole.
        Text(text, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall.copy(fontSize = LabelFontSize, letterSpacing = 0.sp))
    }
}

/**
 * "To the shopping list" where there is no row of a food to put the product on: the comparison opened by itself and the scan
 * in the shop (issue 709). The product goes on this week's list as an own item by its name, the way an own item typed on the
 * list is added (the server keeps a store's product only on a row of a food, issue 711), and [then] the list shows again,
 * with the item once the server has it, or what went wrong.
 */
private fun ownItemUse(shopping: ShoppingSession, then: () -> Unit) = CompareUse(ShoppingMsg.TO_THE_LIST, countedOnly = false) { product, _ ->
    shopping.add(product.name.trim().take(ShoppingExtraInput.MAX_NAME_LENGTH)) {}
    then()
}

/** The width of the column the app keeps in the middle of a wide window; the web client also needs it to find the margins (wheel scrolling). */
internal const val ContentColumnWidthDp = 760

/** The size of the bottom bar labels before the font scale: "Boodschappen" in Dutch is the widest. */
private val LabelFontSize = 10.sp

/** The font scale at which "Progress" still clears its tab's edges on a 360 dp wide screen. */
private const val MaxLabelFontScale = 1.15f
