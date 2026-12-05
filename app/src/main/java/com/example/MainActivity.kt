package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.ModelTraining
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.firebase.DataMindRepository
import com.example.data.firebase.configureAppCheck
import com.example.data.firebase.signOutUser
import com.example.engine.LocalDatasetStore
import com.example.engine.SystemMonitor
import com.example.ui.navigation.DataMindPage
import com.example.ui.navigation.NavSection
import com.example.ui.screens.AiDataChatScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.AutomatedReportsScreen
import com.example.ui.screens.DataCleaningWorkspaceScreen
import com.example.ui.screens.DataEngineeringStudioScreen
import com.example.ui.screens.DataQualityCenterScreen
import com.example.ui.screens.DatasetExplorerScreen
import com.example.ui.screens.DatasetUploadCenterScreen
import com.example.ui.screens.EdaWorkspaceScreen
import com.example.ui.screens.ExecutionHistoryScreen
import com.example.ui.screens.MachineLearningStudioScreen
import com.example.ui.screens.ModelEvaluationCenterScreen
import com.example.ui.screens.OverviewDashboardScreen
import com.example.ui.screens.PipelineManagerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StatisticalAnalysisScreen
import com.example.ui.screens.VisualizationStudioScreen
import com.example.ui.theme.DataMindTheme
import com.example.ui.theme.ElectricCyan
import com.example.ui.viewmodel.DataMindViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before Compose UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            AppContent()
        }
    }
}

@Composable
fun AppContent() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        DataMindTheme(themePreference = "DARK") {
            AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
        }
    } else {
        key(user.uid) {
            AuthenticatedWorkspace(user = user)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthenticatedWorkspace(user: FirebaseUser) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: DataMindViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val dbId = app.getString(R.string.firestore_database_id)
                val db = com.google.firebase.firestore.FirebaseFirestore.getInstance(dbId)
                val repo = DataMindRepository(db)
                val localStore = LocalDatasetStore(app)
                val sysInfo = SystemMonitor.inspect(app, "AUTO")
                DataMindViewModel(
                    repository = repo,
                    localStore = localStore,
                    currentUserId = user.uid,
                    initialDisplayName = user.displayName ?: "Analyst",
                    initialEmail = user.email,
                    initialPhotoUrl = user.photoUrl?.toString(),
                    initialResourceInfo = sysInfo
                )
            }
        }
    )

    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val workspace by viewModel.workspace.collectAsStateWithLifecycle()
    val orchestratorState by viewModel.orchestratorState.collectAsStateWithLifecycle()
    val resourceInfo by viewModel.resourceInfo.collectAsStateWithLifecycle()
    val datasetsState by viewModel.datasetsState.collectAsStateWithLifecycle()
    val pipelinesState by viewModel.pipelinesState.collectAsStateWithLifecycle()
    val analysesState by viewModel.analysesState.collectAsStateWithLifecycle()
    val chatState by viewModel.chatMessagesState.collectAsStateWithLifecycle()

    var currentPage by remember { mutableStateOf(DataMindPage.OVERVIEW) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(workspace.statusMessage, workspace.errorMessage) {
        val msg = workspace.errorMessage ?: workspace.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearNotices()
        }
    }

    // Ensure hardware back button returns from any secondary workspace back to Overview
    BackHandler(enabled = currentPage != DataMindPage.OVERVIEW) {
        currentPage = DataMindPage.OVERVIEW
    }

    val themePref = userProfile?.preferredTheme ?: "DARK"

    DataMindTheme(themePreference = themePref) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpandedScreen = maxWidth >= 840.dp

            val drawerContent: @Composable () -> Unit = {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 16.dp)
                ) {
                    Text(
                        text = "DataMind AI",
                        style = MaterialTheme.typography.headlineSmall,
                        color = ElectricCyan,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    Text(
                        text = workspace.bundle?.datasetName ?: "Autonomous Platform",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    NavSection.entries.forEach { section ->
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        Text(
                            text = section.title.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                        DataMindPage.entries.filter { it.section == section }.forEach { page ->
                            NavigationDrawerItem(
                                label = { Text(page.title) },
                                icon = { Icon(page.icon, contentDescription = page.title) },
                                selected = currentPage == page,
                                onClick = {
                                    currentPage = page
                                    if (!isExpandedScreen) {
                                        scope.launch { drawerState.close() }
                                    }
                                },
                                modifier = Modifier.testTag("nav_${page.route}")
                            )
                        }
                    }
                }
            }

            val mainScaffold: @Composable () -> Unit = {
                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            title = {
                                Column {
                                    Text(currentPage.title, style = MaterialTheme.typography.titleLarge)
                                    workspace.bundle?.let {
                                        Text(
                                            "${it.cleanedTable.name} · ${it.cleanedTable.rowCount}×${it.cleanedTable.columnCount}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ElectricCyan
                                        )
                                    }
                                }
                            },
                            navigationIcon = {
                                if (!isExpandedScreen) {
                                    IconButton(
                                        onClick = { scope.launch { drawerState.open() } },
                                        modifier = Modifier.testTag("open_nav_drawer")
                                    ) {
                                        Icon(Icons.Rounded.Menu, contentDescription = "Open Workspace Menu")
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            )
                        )
                    },
                    bottomBar = {
                        if (!isExpandedScreen) {
                            NavigationBar {
                                val quickPages = listOf(
                                    DataMindPage.OVERVIEW to Icons.Rounded.Dashboard,
                                    DataMindPage.UPLOAD to Icons.Rounded.CloudUpload,
                                    DataMindPage.ML_STUDIO to Icons.Rounded.ModelTraining,
                                    DataMindPage.AI_CHAT to Icons.Rounded.AutoAwesome
                                )
                                quickPages.forEach { (page, icon) ->
                                    NavigationBarItem(
                                        selected = currentPage == page,
                                        onClick = { currentPage = page },
                                        icon = { Icon(icon, contentDescription = page.shortTitle) },
                                        label = { Text(page.shortTitle) }
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .widthIn(max = 900.dp)
                                .fillMaxSize()
                        ) {
                            when (currentPage) {
                                DataMindPage.OVERVIEW -> OverviewDashboardScreen(
                                    bundle = workspace.bundle,
                                    orchestratorState = orchestratorState,
                                    resourceInfo = resourceInfo,
                                    viewModel = viewModel,
                                    onNavigate = { currentPage = it }
                                )

                                DataMindPage.UPLOAD -> DatasetUploadCenterScreen(
                                    datasetsState = datasetsState,
                                    workspace = workspace,
                                    viewModel = viewModel,
                                    onNavigateToExplorer = { currentPage = DataMindPage.EXPLORER }
                                )

                                DataMindPage.EXPLORER -> DatasetExplorerScreen(
                                    bundle = workspace.bundle,
                                    viewModel = viewModel
                                )

                                DataMindPage.QUALITY -> DataQualityCenterScreen(
                                    bundle = workspace.bundle
                                )

                                DataMindPage.CLEANING -> DataCleaningWorkspaceScreen(
                                    bundle = workspace.bundle,
                                    actions = workspace.cleaningActions,
                                    viewModel = viewModel
                                )

                                DataMindPage.ENGINEERING -> DataEngineeringStudioScreen(
                                    bundle = workspace.bundle,
                                    steps = workspace.pipelineSteps,
                                    lastResult = workspace.lastPipelineResult,
                                    viewModel = viewModel
                                )

                                DataMindPage.EDA -> EdaWorkspaceScreen(
                                    bundle = workspace.bundle
                                )

                                DataMindPage.VISUALIZATION -> VisualizationStudioScreen(
                                    bundle = workspace.bundle,
                                    viewModel = viewModel
                                )

                                DataMindPage.STATISTICS -> StatisticalAnalysisScreen(
                                    bundle = workspace.bundle
                                )

                                DataMindPage.ML_STUDIO -> MachineLearningStudioScreen(
                                    bundle = workspace.bundle,
                                    viewModel = viewModel,
                                    onOpenEvaluation = { currentPage = DataMindPage.MODEL_EVAL }
                                )

                                DataMindPage.MODEL_EVAL -> ModelEvaluationCenterScreen(
                                    bundle = workspace.bundle
                                )

                                DataMindPage.AI_CHAT -> AiDataChatScreen(
                                    bundle = workspace.bundle,
                                    chatState = chatState,
                                    streamingAnswer = workspace.streamingChatAnswer,
                                    isBusy = workspace.isChatBusy,
                                    aiNarratorEnabled = userProfile?.aiNarratorEnabled ?: true,
                                    viewModel = viewModel
                                )

                                DataMindPage.REPORTS -> AutomatedReportsScreen(
                                    bundle = workspace.bundle,
                                    viewModel = viewModel
                                )

                                DataMindPage.PIPELINES -> PipelineManagerScreen(
                                    pipelinesState = pipelinesState,
                                    viewModel = viewModel
                                )

                                DataMindPage.HISTORY -> ExecutionHistoryScreen(
                                    analysesState = analysesState,
                                    viewModel = viewModel
                                )

                                DataMindPage.SETTINGS -> SettingsScreen(
                                    userProfile = userProfile,
                                    userDisplayName = user.displayName ?: "Analyst",
                                    userEmail = user.email,
                                    resourceInfo = resourceInfo,
                                    viewModel = viewModel,
                                    onSignOut = {
                                        signOutUser(credentialManager, scope)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (isExpandedScreen) {
                PermanentNavigationDrawer(
                    drawerContent = {
                        PermanentDrawerSheet(modifier = Modifier.width(272.dp)) {
                            drawerContent()
                        }
                    },
                    content = mainScaffold
                )
            } else {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        ModalDrawerSheet(modifier = Modifier.width(288.dp)) {
                            drawerContent()
                        }
                    },
                    content = mainScaffold
                )
            }
        }
    }
}
