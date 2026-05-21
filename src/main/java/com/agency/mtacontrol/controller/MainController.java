package com.agency.mtacontrol.controller;

import com.agency.mtacontrol.model.AWSConfig;
import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.User;
import com.agency.mtacontrol.model.SshCredentialProfile;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.ui.components.InstanceDetailsDialog;
import com.agency.mtacontrol.security.SessionManager;
import com.agency.mtacontrol.security.UserService;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.AWSSessionManager;
import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.agency.mtacontrol.service.cloud.CloudAccountRegistry;
import com.agency.mtacontrol.service.cloud.SessionCacheService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.service.cloud.EC2InstanceService;
import com.agency.mtacontrol.service.cloud.ElasticIPService;
import com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow;
import com.agency.mtacontrol.service.cloud.SpotInstanceService;
import com.agency.mtacontrol.service.cloud.AWSNetworkService;
import com.agency.mtacontrol.service.discovery.AWSDiscoveryService;
import com.agency.mtacontrol.ui.components.AWSIAMConfigDialog;
import com.agency.mtacontrol.ui.components.MFASessionDialog;
import com.agency.mtacontrol.ui.components.AzureConnectionDialog;
import com.agency.mtacontrol.ui.components.AddCloudAccountDialog;
import com.agency.mtacontrol.ui.components.AddManualServerDialog;
import com.agency.mtacontrol.ui.components.AddSecondaryIPsDialog;
import com.agency.mtacontrol.service.cloud.azure.AzureCredentialsManager;
import com.agency.mtacontrol.ui.components.CloudAccountSelector;
import com.agency.mtacontrol.ui.components.NavigationItem;
import com.agency.mtacontrol.ui.components.SearchFilterBar;
import com.agency.mtacontrol.ui.components.BulkIPManagementDialog;
import com.agency.mtacontrol.ui.components.BulkInstanceManagementDialog;
import com.agency.mtacontrol.ui.components.IPCleanupDialog;
import com.agency.mtacontrol.ui.components.InstanceIPMigrationDialog;
import com.agency.mtacontrol.ui.components.PTRManagementDialog;
import com.agency.mtacontrol.ui.components.SecondaryIPRenewalDialog;
import com.agency.mtacontrol.ui.components.RequestSpotInstanceDialog;
import com.agency.mtacontrol.ui.components.IPRenewalWizard;
import com.agency.mtacontrol.ui.components.SpfDmarcDialog;
import com.agency.mtacontrol.ui.components.SpfRecordsViewerDialog;
import com.agency.mtacontrol.ui.components.DkimCheckerDialog;
import com.agency.mtacontrol.ui.components.DkimConfigDialog;
import com.agency.mtacontrol.ui.components.DmarcManagerDialog;
import com.agency.mtacontrol.ui.components.DnsRecordsManagerPane;
import com.agency.mtacontrol.ui.components.PmtaConfigManagerPane;
import com.agency.mtacontrol.ui.components.PmtaDkimPane;
import com.agency.mtacontrol.ui.components.PmtaQueueViewerPane;
import com.agency.mtacontrol.ui.components.PmtaServiceStatusPane;
import com.agency.mtacontrol.ui.components.AuditTrailPane;
import com.agency.mtacontrol.ui.components.DomainHealthDashboard;
import com.agency.mtacontrol.ui.components.SshCredentialManagerDialog;
import com.agency.mtacontrol.ui.components.SetPtrDialog;
import com.agency.mtacontrol.ui.components.NotificationDrawer;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.components.HealthHeatmap;
import com.agency.mtacontrol.ui.components.MetricChip;
import com.agency.mtacontrol.ui.components.SparklineChart;
import com.agency.mtacontrol.ui.components.TimelineView;
import javafx.stage.Stage;
import javafx.stage.Window;
import com.agency.mtacontrol.ui.TableViewEnhancer;
import com.agency.mtacontrol.ui.TableViewStyler;
import com.agency.mtacontrol.ui.components.OperationCenterPanel;
import com.agency.mtacontrol.ui.components.GlobalStatusBar;
import com.agency.mtacontrol.service.OperationHistoryService;
import com.agency.mtacontrol.ui.components.MetricCard;
import com.agency.mtacontrol.ui.components.QuickActionButton;
import com.agency.mtacontrol.ui.components.CollapsibleNavSection;
import com.agency.mtacontrol.ui.components.UserManagementPanel;
import com.agency.mtacontrol.ui.components.AddUserDialog;
import com.agency.mtacontrol.ui.components.UserDetailsDialog;
import com.agency.mtacontrol.ui.components.ExecutionTrackerPanel;
import com.agency.mtacontrol.ui.components.DnsHealthDashboard;
import com.agency.mtacontrol.ui.components.EmailAuthAnalyzerDialog;
import com.agency.mtacontrol.ui.components.DnsPropagationDialog;
import com.agency.mtacontrol.ui.components.ElasticIPAssociateDialog;
import com.agency.mtacontrol.ui.components.ElasticIPDisassociateDialog;
import com.agency.mtacontrol.ui.components.ElasticIPAllocateDialog;
import com.agency.mtacontrol.ui.components.LaunchEC2InstanceDialog;
import com.agency.mtacontrol.ui.components.CreateAzureVMDialog;
import com.agency.mtacontrol.service.cloud.common.ServerCreationConfig;
import com.agency.mtacontrol.ui.components.DnsCredentialsDialog;
import com.agency.mtacontrol.ui.components.GlobalProgressBar;
import com.agency.mtacontrol.ui.components.ConfirmationDialog;
import com.agency.mtacontrol.ui.components.DialogUtils;
import com.agency.mtacontrol.ui.components.EmptyState;
import com.agency.mtacontrol.ui.components.StatusBadge;
import com.agency.mtacontrol.ui.components.BreadcrumbNav;
import com.agency.mtacontrol.ui.components.CommandPalette;
import com.agency.mtacontrol.ui.components.KeyboardShortcutLegend;
import com.agency.mtacontrol.ui.components.SkeletonLoader;
import com.agency.mtacontrol.ui.ThemeManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.KeyboardShortcutManager;
import com.agency.mtacontrol.service.dns.DnsBlacklistService;
import com.agency.mtacontrol.service.dns.DnsVerificationService;
import com.agency.mtacontrol.service.dns.DnsAuditService;
import com.agency.mtacontrol.security.Permission;
import com.agency.mtacontrol.security.PermissionBridge;
import com.agency.mtacontrol.security.LicenseManager;
import com.agency.mtacontrol.security.Role;
import com.agency.mtacontrol.security.UserLicense;
import com.agency.mtacontrol.security.PermissionGuard;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.AutoRefreshService;
import com.agency.mtacontrol.service.ThresholdAlertService;
import com.agency.mtacontrol.service.ServerHealthDashboard;
import com.agency.mtacontrol.service.OperationAuditLog;
import com.agency.mtacontrol.automation.ui.AutomationPanel;
import com.agency.mtacontrol.automation.service.WorkflowService;
import com.agency.mtacontrol.model.TeamSyncConfig;
import com.agency.mtacontrol.service.sync.S3SyncService;
import com.agency.mtacontrol.service.sync.TeamSyncConfigStore;
import com.agency.mtacontrol.ui.components.SyncStatusIndicator;
import com.agency.mtacontrol.ui.components.TeamSyncSetupDialog;
import com.agency.mtacontrol.ui.components.RenameTableIntegration;
import com.agency.mtacontrol.service.rename.Ec2RenameService;
import com.agency.mtacontrol.service.rename.AzureRenameService;
import com.agency.mtacontrol.service.rename.ManualServerRenameService;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javafx.scene.Node;
import javafx.scene.input.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Main application controller with AWS-style layout:
 * - Top navigation bar
 * - Left sidebar with navigation
 * - Main content area
 */
public class MainController {

    private static final Logger log = LoggerFactory.getLogger(MainController.class);

    // DNS propagation check constants
    private static final int MIN_REQUIRED_A_RECORDS = 1;  // Minimum A records needed to confirm DNS propagation

    private final VaultService vaultService;
    private final UserService userService;
    private final SessionManager sessionManager;
    private final Runnable onLogout;

    // AWS Services - IAM Role with MFA (supports multiple accounts)
    private final CloudAccountRegistry cloudAccountRegistry;
    private final AWSSessionManager awsSessionManager; // Kept for backward compatibility, points to active session

    private BorderPane root;
    private VBox sideNav;
    private ScrollPane sideNavScroll;
    private StackPane contentArea;

    // Navigation items - MTA Operations
    private NavigationItem dashboardNav;
    private NavigationItem emailHealthNav;
    private NavigationItem queueMonitorNav;

    // Navigation items - PMTA Management
    private NavigationItem pmtaStatusNav;
    private NavigationItem realtimeMonitorNav;

    // Universal detach support: each show*() view registers a factory here so
    // the breadcrumb-level Detach button can pop the current view into a new window.
    private Button breadcrumbDetachBtn;
    private MenuButton breadcrumbWindowsMenu;
    /** Small colored dot next to the breadcrumb that matches the active sidebar section's category color. */
    private Region breadcrumbSectionDot;
    private String currentDetachId;
    private String currentDetachTitle;
    private java.util.function.Supplier<javafx.scene.Parent> currentDetachFactory;
    private NavigationItem pmtaConfigNav;
    private NavigationItem pmtaDkimNav;
    private NavigationItem pmtaQueueNav;

    // Navigation items - AWS Cloud
    private NavigationItem awsInstancesNav;
    private NavigationItem awsElasticIpsNav;
    private NavigationItem awsSpotInstancesNav;

    // Navigation items - Azure Cloud
    private NavigationItem azureVmsNav;
    private NavigationItem azurePublicIpsNav;

    // Navigation items - Manual Servers
    private NavigationItem manualServersNav;

    // Navigation items - Operations (DNS moved here)
    private NavigationItem dnsNav;
    private NavigationItem dnsRecordsNav;

    // Navigation items - Operations
    private NavigationItem dmarcNav;
    private NavigationItem serverHealthNav;
    private NavigationItem sshCredentialsNav;
    private NavigationItem dnsRegistryNav;
    private NavigationItem bulkOpsNav;
    private NavigationItem automationNav;
    private NavigationItem auditLogNav;

    // Navigation items - Admin
    private NavigationItem settingsNav;

    // AWS Session UI
    private Button awsSessionBtn;
    private Label awsSessionStatus;
    private javafx.scene.shape.Circle awsSessionIndicator;
    private Timeline sessionTimer;
    private CloudAccountSelector cloudAccountSelector;

    // Cached discovery data (combined - kept for backward compatibility)
    private final ObservableList<Server> cachedServers = FXCollections.observableArrayList();
    private final ObservableList<IpAllocation> cachedElasticIps = FXCollections.observableArrayList();

    // Per-account data cache for instant switching between accounts
    private final java.util.Map<String, java.util.List<Server>> perAccountServers = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, java.util.List<IpAllocation>> perAccountElasticIps = new java.util.concurrent.ConcurrentHashMap<>();

    // Provider-specific cached data
    private final ObservableList<Server> cachedAwsServers = FXCollections.observableArrayList();
    private final ObservableList<Server> cachedAzureVms = FXCollections.observableArrayList();
    private final ObservableList<Server> cachedManualServers = FXCollections.observableArrayList();
    private final ObservableList<IpAllocation> cachedAwsElasticIps = FXCollections.observableArrayList();
    private final ObservableList<com.agency.mtacontrol.service.cloud.common.CloudPublicIP> cachedAzurePublicIps = FXCollections.observableArrayList();
    private final ObservableList<com.agency.mtacontrol.model.SpotInstance> cachedSpotInstances = FXCollections.observableArrayList();

    // Filtered lists for search/filter functionality
    private final ObservableList<Server> filteredServers = FXCollections.observableArrayList();
    private final ObservableList<IpAllocation> filteredElasticIps = FXCollections.observableArrayList();
    private final ObservableList<com.agency.mtacontrol.model.SpotInstance> filteredSpotInstances = FXCollections.observableArrayList();
    private final ObservableList<Server> filteredAwsServers = FXCollections.observableArrayList();
    private final ObservableList<Server> filteredAzureVms = FXCollections.observableArrayList();
    private final ObservableList<Server> filteredManualServers = FXCollections.observableArrayList();

    // Dashboard stat labels (for live updates) - using MetricCard now
    private MetricCard instancesCard;
    private MetricCard ipsCard;
    private MetricCard deliveryRateCard;
    private MetricCard queueSizeCard;
    private MetricCard bounceRateCard;
    private MetricCard rblStatusCard;
    private MetricCard pmtaCard;
    private MetricCard dnsCard;
    private com.agency.mtacontrol.ui.components.HealthHeatmap<Server> dashboardHeatmap;

    // Operation Center Panel
    private OperationCenterPanel operationCenterPanel;

    // Navigation sections (collapsible)
    private CollapsibleNavSection mtaOpsSection;
    private CollapsibleNavSection pmtaSection;
    private CollapsibleNavSection awsSection;
    private CollapsibleNavSection azureSection;
    private CollapsibleNavSection manualServersSection;
    private CollapsibleNavSection opsSection;
    private CollapsibleNavSection adminSection;

    // UX components
    private BreadcrumbNav breadcrumbNav;
    private HBox accountContextBar;
    private KeyboardShortcutLegend shortcutLegend;
    private boolean sidebarCollapsed = false;
    private FontIcon sidebarCollapseIcon;

    // Automation
    private WorkflowService workflowService;

    // Team Sync
    private S3SyncService s3SyncService;
    private TeamSyncConfigStore syncConfigStore;
    private SyncStatusIndicator syncStatusIndicator;

    // Cached pane instances (avoid recreating on every navigation)
    private PmtaServiceStatusPane cachedPmtaStatusPane;
    private PmtaDkimPane cachedPmtaDkimPane;
    private PmtaQueueViewerPane cachedPmtaQueuePane;
    private PmtaConfigManagerPane cachedPmtaConfigPane;
    private DnsRecordsManagerPane cachedDnsRecordsPane;
    private AuditTrailPane cachedAuditTrailPane;
    private Pane cachedAwsInstancesView;
    private Pane cachedAwsElasticIpsView;

    // Shared background executor (replaces raw new Thread() calls)
    private final com.agency.mtacontrol.service.ResilientExecutor backgroundExecutor =
        new com.agency.mtacontrol.service.ResilientExecutor(4, 16, 100);

    public MainController(VaultService vaultService, UserService userService,
                          SessionManager sessionManager, Runnable onLogout) {
        this(vaultService, userService, sessionManager, onLogout, null, null);
    }

    public MainController(VaultService vaultService, UserService userService,
                          SessionManager sessionManager, Runnable onLogout,
                          S3SyncService s3SyncService, TeamSyncConfigStore syncConfigStore) {
        log.info("MainController constructor started");
        this.vaultService = vaultService;
        this.s3SyncService = s3SyncService;
        this.syncConfigStore = syncConfigStore;
        // Share the sync handle with components that need to pause-during-op
        // (currently bulk rename; future ops follow the same pattern).
        RenameTableIntegration.setSyncService(s3SyncService);
        this.cloudAccountRegistry = new CloudAccountRegistry();
        this.cloudAccountRegistry.setVaultService(vaultService);

        // Enable session caching — sessions persist across app restarts (encrypted on disk)
        java.nio.file.Path sessionCacheDir = java.nio.file.Paths.get(
                System.getProperty("user.home"), ".config", "mta-control-center-preview");
        SessionCacheService sessionCacheService = new SessionCacheService(sessionCacheDir);

        // Set current username for session ownership — prevents session leakage between users
        String currentUser = null;
        if (sessionManager.getCurrentUser() != null) {
            currentUser = sessionManager.getCurrentUser().getUsername();
        } else if (UserSession.getInstance().isAuthenticated()) {
            currentUser = UserSession.getInstance().getUsername();
        }
        if (currentUser != null) {
            sessionCacheService.setCurrentUsername(currentUser);
        }

        sessionCacheService.cleanupExpired();
        this.cloudAccountRegistry.setSessionCacheService(sessionCacheService);

        this.awsSessionManager = new AWSSessionManager(); // Legacy reference, synced with active account

        // Sync awsSessionManager with active account for backward compatibility
        cloudAccountRegistry.activeAccountProperty().addListener((obs, oldAcc, newAcc) -> {
            if (newAcc != null) {
                AWSSessionManager activeManager = cloudAccountRegistry.getSessionManager(newAcc);
                if (activeManager != null) {
                    // Register workflow executors when active account changes and has session
                    if (activeManager.hasActiveSession()) {
                        registerWorkflowNodeExecutorsForAccount(newAcc);
                    }
                }
            }
            onAccountSwitched(oldAcc, newAcc);
        });
        this.userService = userService;
        this.sessionManager = sessionManager;
        this.onLogout = onLogout;

        // Initialize workflow service
        java.nio.file.Path dataDir = java.nio.file.Paths.get(
                System.getProperty("user.home"), ".config", "mta-control-center-preview");
        this.workflowService = new WorkflowService(dataDir);

        // Register non-AWS workflow executors (Desec, AdvancedLogic)
        // AWS executors will be registered when MFA session starts
        workflowService.registerNodeExecutors(vaultService, null);

        // Load AWS config from vault (including multiple accounts)
        // Session cache auto-restores cached AWS sessions during addAccount()
        log.info("Loading AWS config...");
        loadAwsConfigFromVault();
        // After loading accounts, restore THIS user's last-chosen account from
        // their workspace. Without this, the registry's first-load picks would
        // win — which was prior behavior, but now we honor user preference.
        restorePreferredCloudAccount();

        // Check if any sessions were restored from cache and register executors
        for (CloudAccount account : cloudAccountRegistry.getVisibleAccounts()) {
            if (account.getProvider() == CloudAccount.Provider.AWS) {
                AWSSessionManager sm = cloudAccountRegistry.getSessionManager(account);
                if (sm != null && sm.hasActiveSession()) {
                    log.info("Session restored from cache for account: {}, registering executors",
                            account.getAlias());
                    registerWorkflowNodeExecutorsForAccount(account);
                    // Show toast after UI is built (deferred)
                    String alias = account.getAlias();
                    javafx.application.Platform.runLater(() ->
                            ToastNotification.success("AWS session restored for " + alias));
                }
            }
        }

        log.info("Building UI...");
        buildUI();

        // Load revoked license IDs from vault
        if (vaultService.getCurrentVault() != null) {
            LicenseManager.getInstance(dataDir).loadRevokedIds(
                    vaultService.getCurrentVault().getSettings().getRevokedLicenseIds());
        }

        // Enforce account access — switch away from restricted accounts for this user
        cloudAccountRegistry.enforceAccountAccess();

        log.info("Setting up session timer...");
        setupSessionTimer();
        log.info("Setting up operation callbacks...");
        try {
            setupOperationCallbacks();
            log.info("Operation callbacks setup completed");
        } catch (Exception e) {
            log.error("Failed to setup operation callbacks", e);
        }

        // Register all operations in the central registry for discovery.
        registerOperations();

        log.info("Showing dashboard...");
        showDashboard();

        // Apply saved density mode to scene root
        try {
            com.agency.mtacontrol.service.UserPreferencesService prefs0 =
                com.agency.mtacontrol.service.UserPreferencesService.getInstance();
            if (prefs0 != null) {
                Platform.runLater(() -> applyDensityModeToScene(prefs0.getDensityMode()));
            }
        } catch (Exception ignored) {}

        // Wire sidebar badge counts to live operation state
        try {
            wireSidebarBadgeCounts();
        } catch (Exception ex) {
            log.warn("Failed to wire sidebar badge counts: {}", ex.getMessage());
        }

        // Defer non-critical inits to after the first paint so the main window
        // appears instantly. A 300ms PauseTransition lets the initial scene
        // render before we start Timelines, schedulers, BackgroundJobManager,
        // etc. — measurable startup-latency reduction, no functional change.
        javafx.animation.PauseTransition deferredInit =
                new javafx.animation.PauseTransition(javafx.util.Duration.millis(300));
        deferredInit.setOnFinished(deferredEvent -> startDeferredInitialization());
        deferredInit.play();

        log.info("MainController constructor completed");
    }

    /**
     * Kick off initialization that isn't needed to render the first frame:
     * - Dashboard heatmap polling Timeline
     * - Sparkline sampling
     * - ScheduledOperationService
     * - TaskTrayService attachment
     * - BackgroundJobManager boot + crash-recovery prompt
     * - Welcome tour first-launch check
     *
     * Called ~300ms after the constructor finishes, so the main window has
     * already appeared to the user before any of this runs.
     */
    private void startDeferredInitialization() {
        // Start dashboard heatmap auto-refresh (every 30s)
        try {
            javafx.animation.Timeline heatmapPoll = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.seconds(30),
                    e -> refreshDashboardHeatmap()));
            heatmapPoll.setCycleCount(javafx.animation.Animation.INDEFINITE);
            heatmapPoll.play();
        } catch (Exception ignored) {}

        // Start sparkline polling (15s) — pushes live samples onto dashboard charts
        try {
            startSparklinePolling();
        } catch (Exception ignored) {}

        // Start scheduled operations service and register action handlers
        try {
            com.agency.mtacontrol.service.ScheduledOperationService sched =
                    com.agency.mtacontrol.service.ScheduledOperationService.getInstance();
            sched.registerAction("refresh-health", this::refreshServerHealth);
            sched.registerAction("refresh-current-view", this::refreshCurrentView);
            sched.registerAction("refresh-dashboard-heatmap", this::refreshDashboardHeatmap);
            sched.start();
        } catch (Exception e) {
            log.warn("ScheduledOperationService failed to start: {}", e.getMessage());
        }

        // Wire the task-tray service to the OperationManager so every running
        // operation auto-appears as a pill alongside minimized dialogs.
        try {
            com.agency.mtacontrol.service.TaskTrayService.getInstance().attachToOperationManager();
        } catch (Exception e) {
            log.warn("TaskTrayService failed to attach: {}", e.getMessage());
        }

        // Boot the BackgroundJobManager (bounded worker pool + heartbeat +
        // shutdown hook) and check for jobs that were interrupted by a crash
        // on the previous launch. If any are found, show the recovery dialog
        // once the main window is visible.
        try {
            com.agency.mtacontrol.service.job.BackgroundJobManager jobManager =
                    com.agency.mtacontrol.service.job.BackgroundJobManager.getInstance();
            java.util.List<com.agency.mtacontrol.service.db.OperationRepository.OperationRecord> interrupted =
                    jobManager.findInterruptedFromLastSession();
            if (!interrupted.isEmpty()) {
                Platform.runLater(() -> {
                    try {
                        javafx.stage.Window owner = contentArea.getScene() != null
                                ? contentArea.getScene().getWindow() : null;
                        new com.agency.mtacontrol.ui.components.InterruptedJobsDialog(owner, interrupted)
                                .showAndWait();
                    } catch (Exception ex) {
                        log.warn("InterruptedJobsDialog failed: {}", ex.getMessage());
                    }
                });
            }
        } catch (Exception e) {
            log.warn("BackgroundJobManager bootstrap failed: {}", e.getMessage());
        }

        log.info("Deferred initialization complete");
    }

    /**
     * Register all 26 Operation implementations in the central
     * {@link com.agency.mtacontrol.service.operation.OperationRegistry}
     * so they're discoverable via {@code registry.create("id")} for
     * the command palette, menus, and programmatic launching.
     */
    private void registerOperations() {
        var reg = com.agency.mtacontrol.service.operation.OperationRegistry.instance();

        // AWS IPs
        reg.register("ip-allocate", "aws",
                () -> new com.agency.mtacontrol.service.operation.impl.ElasticIpAllocateOperation(
                        new com.agency.mtacontrol.service.cloud.ElasticIPService(createActiveClientFactory())));
        reg.register("ip-associate", "aws",
                () -> new com.agency.mtacontrol.service.operation.impl.ElasticIpAssociateOperation(
                        new com.agency.mtacontrol.service.cloud.ElasticIPService(createActiveClientFactory())));
        reg.register("ip-disassociate", "aws",
                () -> new com.agency.mtacontrol.service.operation.impl.ElasticIpDisassociateOperation(
                        new com.agency.mtacontrol.service.cloud.ElasticIPService(createActiveClientFactory())));
        reg.register("ip-release", "aws",
                () -> new com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation(
                        new com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow(createActiveClientFactory())));
        reg.register("ip-cleanup-orphaned", "aws",
                () -> new com.agency.mtacontrol.service.operation.impl.CleanupOrphanedIpsOperation(
                        new com.agency.mtacontrol.workflow.IPCleanupWorkflow(createActiveClientFactory())));
        reg.register("ip-cleanup-by-ptr", "aws",
                () -> new com.agency.mtacontrol.service.operation.impl.CleanupByPtrPatternOperation(
                        new com.agency.mtacontrol.workflow.IPCleanupWorkflow(createActiveClientFactory())));
        reg.register("ip-add-secondary", "aws",
                () -> new com.agency.mtacontrol.service.operation.impl.AddSecondaryIpsOperation(
                        new com.agency.mtacontrol.service.cloud.AWSNetworkService(createActiveClientFactory())));
        reg.register("ip-migration", "aws",
                () -> new com.agency.mtacontrol.service.operation.impl.InstanceIpMigrationOperation(
                        new com.agency.mtacontrol.workflow.InstanceIPMigrationWorkflow(createActiveClientFactory()),
                        com.agency.mtacontrol.service.operation.impl.InstanceIpMigrationOperation.Variant.ALL_SECONDARIES));
        reg.register("ip-renewal", "aws",
                () -> new com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation(
                        new com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService(createActiveClientFactory())));

        reg.register("ip-migration-specific", "aws",
                () -> new com.agency.mtacontrol.service.operation.impl.InstanceIpMigrationOperation(
                        new com.agency.mtacontrol.workflow.InstanceIPMigrationWorkflow(createActiveClientFactory()),
                        com.agency.mtacontrol.service.operation.impl.InstanceIpMigrationOperation.Variant.SPECIFIC_IPS));

        // Bulk IP Management variants (5)
        for (var variant : com.agency.mtacontrol.service.operation.impl.BulkIpManagementOperation.Variant.values()) {
            String id = "bulk-ip-" + variant.name().toLowerCase().replace('_', '-');
            reg.register(id, "aws", () -> new com.agency.mtacontrol.service.operation.impl.BulkIpManagementOperation(
                    new com.agency.mtacontrol.workflow.BulkIPManagementWorkflow(createActiveClientFactory()), variant));
        }

        // Bulk Instance State variants (4)
        for (var variant : com.agency.mtacontrol.service.operation.impl.BulkInstanceStateOperation.Variant.values()) {
            String id = "instance-" + variant.name().toLowerCase();
            reg.register(id, "aws", () -> new com.agency.mtacontrol.service.operation.impl.BulkInstanceStateOperation(
                    new com.agency.mtacontrol.workflow.BulkInstanceManagementWorkflow(createActiveClientFactory()), variant));
        }

        // PTR Management variants (2)
        for (var variant : com.agency.mtacontrol.service.operation.impl.PtrManagementOperation.Variant.values()) {
            String id = "ptr-" + variant.name().toLowerCase().replace('_', '-');
            reg.register(id, "dns", () -> new com.agency.mtacontrol.service.operation.impl.PtrManagementOperation(
                    new com.agency.mtacontrol.workflow.PTRManagementWorkflow(createActiveClientFactory()), variant));
        }

        // AWS Instances
        reg.register("instance-launch", "aws",
                () -> new com.agency.mtacontrol.service.operation.impl.LaunchEc2InstancesOperation(
                        new com.agency.mtacontrol.service.cloud.EC2InstanceService(createActiveClientFactory())));

        // DNS
        reg.register("ptr-set-grouped", "dns", com.agency.mtacontrol.service.operation.impl.SetPtrOperation::new);
        reg.register("dns-propagation", "dns", com.agency.mtacontrol.service.operation.impl.DnsPropagationCheckOperation::new);
        reg.register("dns-blacklist", "dns", com.agency.mtacontrol.service.operation.impl.BlacklistCheckOperation::new);
        reg.register("dns-email-auth", "dns", com.agency.mtacontrol.service.operation.impl.EmailAuthAnalyzerOperation::new);
        reg.register("dns-spf-dmarc", "dns",
                () -> new com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation(
                        new com.agency.mtacontrol.service.dns.SpfDmarcService(), (p, c) -> null));
        reg.register("dns-record-bulk", "dns", com.agency.mtacontrol.service.operation.impl.DnsRecordBulkOperation::new);

        // PMTA
        reg.register("dkim-config", "pmta", com.agency.mtacontrol.service.operation.impl.DkimConfigOperation::new);
        reg.register("dkim-check", "pmta", com.agency.mtacontrol.service.operation.impl.DkimCheckerOperation::new);
        reg.register("pmta-status", "pmta", com.agency.mtacontrol.service.operation.impl.PmtaStatusCheckOperation::new);
        reg.register("pmta-queues", "pmta", com.agency.mtacontrol.service.operation.impl.PmtaQueueCheckOperation::new);

        // Ops
        reg.register("report-export", "ops", com.agency.mtacontrol.service.operation.impl.ReportExportOperation::new);
        reg.register("server-health", "ops", com.agency.mtacontrol.service.operation.impl.ServerHealthCheckOperation::new);
        reg.register("ssh-test", "ops", com.agency.mtacontrol.service.operation.impl.SshConnectionTestOperation::new);
        reg.register("dns-health", "dns", com.agency.mtacontrol.service.operation.impl.DnsHealthCheckOperation::new);

        log.info("Registered {} operations in OperationRegistry", reg.size());
    }

    /**
     * Set up callbacks for operation completion notifications.
     */
    private void setupOperationCallbacks() {
        OperationManager manager = OperationManager.getInstance();

        // Notify when operation completes with errors — only for ops owned by the current user
        // (or admin viewing a team member's op, with owner name prefixed).
        manager.setOnOperationComplete(op -> {
            if (!OperationManager.isVisibleToCurrentUser(op)) return;
            if (op.hasErrors()) {
                Platform.runLater(() -> {
                    try {
                        com.agency.mtacontrol.security.UserSession session =
                                com.agency.mtacontrol.security.UserSession.getInstance();
                        String me = session.getUsername();
                        String owner = op.getUsername();
                        boolean mine = me != null && me.equals(owner);
                        StringBuilder msg = new StringBuilder();
                        if (!mine && owner != null && !owner.isEmpty()) {
                            msg.append(owner).append(" — ");
                        }
                        msg.append(op.getName())
                           .append(" completed with ")
                           .append(op.getErrorCount())
                           .append(" error(s)");
                        ToastNotification.warning(msg.toString(), 8000);
                    } catch (Exception e) {
                        log.error("Failed to show completion toast", e);
                    }
                });
            }
            // Auto-refresh DNS Registry if it's loaded (picks up newly registered records)
            Platform.runLater(() -> {
                if (dnsRegistryPane != null) {
                    dnsRegistryPane.refresh();
                }
            });
        });

        // Notify when operation fails. Two cases:
        //   1) Current user's own op fails → normal red toast.
        //   2) Admin sees another team-member's op fail → prefixed with owner name
        //      so admins can monitor their team without pinning the dashboard.
        manager.setOnOperationFailed(op -> {
            if (!OperationManager.isVisibleToCurrentUser(op)) return;
            Platform.runLater(() -> {
                try {
                    com.agency.mtacontrol.security.UserSession session =
                            com.agency.mtacontrol.security.UserSession.getInstance();
                    String me = session.getUsername();
                    String owner = op.getUsername();
                    boolean mine = me != null && me.equals(owner);

                    StringBuilder msg = new StringBuilder();
                    if (!mine && owner != null && !owner.isEmpty()) {
                        msg.append(owner).append(" — ");
                    }
                    msg.append(op.getName()).append(" failed");
                    if (op.hasErrors()) {
                        msg.append(" · ").append(op.getErrorCount()).append(" error(s)");
                    }
                    ToastNotification.error(msg.toString(), 8000);
                } catch (Exception e) {
                    log.error("Failed to show failure toast", e);
                }
            });
        });
    }

    /**
     * Persist the active cloud account choice to this user's workspace so the
     * next login reopens on the same account. Per-user; never leaks across users.
     */
    private void persistPreferredCloudAccount(CloudAccount account) {
        if (account == null || account.getId() == null) return;
        if (vaultService == null) return;
        String username = com.agency.mtacontrol.security.UserSession.getInstance().getUsername();
        if (username == null) return;
        try {
            com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
            if (ws == null) return;
            if (!account.getId().equals(ws.getPreferredCloudAccountId())) {
                ws.setPreferredCloudAccountId(account.getId());
                vaultService.saveUserWorkspaceAsync(username, ws);
                log.debug("Saved preferred cloud account '{}' for user '{}'", account.getAlias(), username);
            }
        } catch (Exception e) {
            log.warn("Failed to persist preferred cloud account for user '{}'", username, e);
        }
    }

    /**
     * Restore this user's preferred cloud account selection (per-user, from
     * UserWorkspace) right after vault load. If they have one and it's still
     * visible to them, switch to it. Otherwise leave whatever was auto-selected
     * by the registry as the fallback.
     */
    private void restorePreferredCloudAccount() {
        if (vaultService == null || cloudAccountRegistry == null) return;
        String username = com.agency.mtacontrol.security.UserSession.getInstance().getUsername();
        if (username == null) return;
        try {
            com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
            if (ws == null) return;
            String preferredId = ws.getPreferredCloudAccountId();
            if (preferredId == null || preferredId.isBlank()) return;
            CloudAccount target = cloudAccountRegistry.getVisibleAccounts().stream()
                    .filter(a -> preferredId.equals(a.getId()))
                    .findFirst().orElse(null);
            if (target != null) {
                CloudAccount current = cloudAccountRegistry.getActiveAccount();
                if (current == null || !preferredId.equals(current.getId())) {
                    cloudAccountRegistry.setActiveAccount(target);
                    log.info("Restored preferred cloud account '{}' for user '{}'", target.getAlias(), username);
                }
            } else {
                log.debug("Preferred cloud account '{}' for user '{}' is not visible to them — keeping fallback",
                        preferredId, username);
            }
        } catch (Exception e) {
            log.warn("Failed to restore preferred cloud account for user '{}'", username, e);
        }
    }

    /**
     * Loads AWS IAM configuration from encrypted vault.
     * Creates CloudAccount entries in the registry for multi-account support.
     */
    private void loadAwsConfigFromVault() {
        try {
            var vault = vaultService.getCurrentVault();
            if (vault != null) {
                var awsConfig = vault.getAwsConfig();
                if (awsConfig != null && awsConfig.isConfigured()) {
                    // Legacy: configure the old awsSessionManager
                    awsSessionManager.configure(
                            awsConfig.getRoleArn(),
                            awsConfig.getMfaSerialNumber(),
                            awsConfig.getExternalId(),
                            awsConfig.getAwsRegion()
                    );
                    // Load credentials based on mode
                    if (awsConfig.isVaultCredentialMode()
                            && awsConfig.getAccessKeyId() != null
                            && awsConfig.getSecretAccessKey() != null) {
                        awsSessionManager.setBaseCredentialsFromKeys(
                                awsConfig.getAccessKeyId(),
                                awsConfig.getSecretAccessKey());
                        log.info("Loaded vault-mode credentials for AWS session");
                    } else {
                        awsSessionManager.setBaseCredentialsFromProfile(awsConfig.getAwsProfile());
                    }
                    awsSessionManager.setSessionDuration(
                            java.time.Duration.ofMinutes(awsConfig.getSessionDurationMinutes())
                    );

                    // Create a CloudAccount from the legacy config
                    CloudAccount legacyAccount = new CloudAccount();
                    legacyAccount.setAlias("Default Account");
                    legacyAccount.setRoleArn(awsConfig.getRoleArn());
                    legacyAccount.setMfaSerialNumber(awsConfig.getMfaSerialNumber());
                    legacyAccount.setExternalId(awsConfig.getExternalId());
                    legacyAccount.setRegion(awsConfig.getAwsRegion());
                    legacyAccount.setAwsProfile(awsConfig.getAwsProfile());
                    legacyAccount.setSessionDurationMinutes(awsConfig.getSessionDurationMinutes());
                    legacyAccount.setDefault(true);

                    // Pass credential mode and vault keys to CloudAccount
                    legacyAccount.setCredentialMode(awsConfig.getCredentialMode());
                    if (awsConfig.isVaultCredentialMode()) {
                        legacyAccount.setVaultAccessKeyId(awsConfig.getAccessKeyId());
                        legacyAccount.setVaultSecretAccessKey(awsConfig.getSecretAccessKey());
                    }

                    // Load persisted cloud accounts FIRST (before adding legacy)
                    // so that addAccount() doesn't overwrite saved accounts in the vault
                    cloudAccountRegistry.loadAccounts();

                    // Only add legacy account if no matching account already loaded from vault
                    boolean legacyExists = cloudAccountRegistry.getVisibleAccounts().stream().anyMatch(a ->
                            "Default Account".equals(a.getAlias())
                            && a.getProvider() == CloudAccount.Provider.AWS);
                    if (!legacyExists) {
                        cloudAccountRegistry.addAccount(legacyAccount);
                    }

                    log.info("Loaded AWS config from vault and created CloudAccount: {}", awsConfig);
                } else {
                    // No legacy AWS config - still load persisted cloud accounts
                    cloudAccountRegistry.loadAccounts();
                }
            }
        } catch (Exception e) {
            log.warn("Could not load AWS config from vault", e);
        }
    }

    /**
     * Saves AWS IAM configuration to encrypted vault and updates CloudAccountRegistry.
     */
    private void saveAwsConfigToVault() {
        saveAwsConfigToVault(null, null, null);
    }

    private void saveAwsConfigToVault(String credentialMode, String accessKeyId, String secretAccessKey) {
        try {
            var vault = vaultService.getCurrentVault();
            if (vault != null) {
                var awsConfig = vault.getAwsConfig();
                awsConfig.setRoleArn(awsSessionManager.getRoleArn());
                awsConfig.setMfaSerialNumber(awsSessionManager.getMfaSerialNumber());
                awsConfig.setExternalId(awsSessionManager.getExternalId());
                awsConfig.setRegion(awsSessionManager.getRegion().id());
                awsConfig.setAwsProfile(awsSessionManager.getAwsProfile());
                awsConfig.setSessionDurationMinutes((int) awsSessionManager.getSessionDuration().toMinutes());

                // Save credential mode and keys if provided
                if (credentialMode != null) {
                    awsConfig.setCredentialMode(credentialMode);
                    if ("vault".equals(credentialMode)) {
                        awsConfig.setAccessKeyId(accessKeyId);
                        awsConfig.setSecretAccessKey(secretAccessKey);
                    } else {
                        // Clear stored keys when switching to profile mode
                        awsConfig.setAccessKeyId(null);
                        awsConfig.setSecretAccessKey(null);
                    }
                }

                vault.setAwsConfig(awsConfig);
                vaultService.saveCurrentVaultAsync();
                log.info("Saved AWS config to vault (credentialMode={})", awsConfig.getCredentialMode());

                // Update CloudAccountRegistry with new config
                refreshCloudAccountFromConfig(awsConfig);
            }
        } catch (Exception e) {
            log.error("Failed to save AWS config to vault", e);
        }
    }

    /**
     * Refreshes the CloudAccount in registry with updated config.
     */
    private void refreshCloudAccountFromConfig(com.agency.mtacontrol.model.AWSConfig awsConfig) {
        try {
            // Find and update the default account, or create if not exists
            CloudAccount existingAccount = cloudAccountRegistry.getVisibleAccounts().stream()
                    .filter(CloudAccount::isDefault)
                    .findFirst()
                    .orElse(null);

            if (existingAccount != null) {
                // Update existing account fields
                existingAccount.setRoleArn(awsConfig.getRoleArn());
                existingAccount.setMfaSerialNumber(awsConfig.getMfaSerialNumber());
                existingAccount.setExternalId(awsConfig.getExternalId());
                existingAccount.setRegion(awsConfig.getAwsRegion());
                existingAccount.setAwsProfile(awsConfig.getAwsProfile());
                existingAccount.setSessionDurationMinutes(awsConfig.getSessionDurationMinutes());

                // Pass credential mode and vault keys
                existingAccount.setCredentialMode(awsConfig.getCredentialMode());
                if (awsConfig.isVaultCredentialMode()) {
                    existingAccount.setVaultAccessKeyId(awsConfig.getAccessKeyId());
                    existingAccount.setVaultSecretAccessKey(awsConfig.getSecretAccessKey());
                } else {
                    existingAccount.setVaultAccessKeyId(null);
                    existingAccount.setVaultSecretAccessKey(null);
                }

                // Reconfigure the registry's session manager with the new values
                cloudAccountRegistry.updateAccount(existingAccount);

                // End the session to force re-authentication with new config
                AWSSessionManager sessionManager = cloudAccountRegistry.getSessionManager(existingAccount);
                if (sessionManager != null) {
                    sessionManager.endSession();
                }

                log.info("Updated CloudAccount and session manager with new config");
            } else {
                // Create new account
                CloudAccount newAccount = new CloudAccount();
                newAccount.setAlias("Default Account");
                newAccount.setRoleArn(awsConfig.getRoleArn());
                newAccount.setMfaSerialNumber(awsConfig.getMfaSerialNumber());
                newAccount.setExternalId(awsConfig.getExternalId());
                newAccount.setRegion(awsConfig.getAwsRegion());
                newAccount.setAwsProfile(awsConfig.getAwsProfile());
                newAccount.setSessionDurationMinutes(awsConfig.getSessionDurationMinutes());
                newAccount.setDefault(true);

                // Pass credential mode and vault keys
                newAccount.setCredentialMode(awsConfig.getCredentialMode());
                if (awsConfig.isVaultCredentialMode()) {
                    newAccount.setVaultAccessKeyId(awsConfig.getAccessKeyId());
                    newAccount.setVaultSecretAccessKey(awsConfig.getSecretAccessKey());
                }

                cloudAccountRegistry.addAccount(newAccount);
                log.info("Created new CloudAccount from config");
            }

            // Update the cloud account selector UI
            if (cloudAccountSelector != null) {
                Platform.runLater(() -> cloudAccountSelector.refresh());
            }
        } catch (Exception e) {
            log.error("Failed to refresh CloudAccount from config", e);
        }
    }

    /**
     * Timer to update AWS session status every 30 seconds (sufficient for session expiry display).
     */
    private void setupSessionTimer() {
        sessionTimer = new Timeline(new KeyFrame(Duration.seconds(30), e -> updateAwsSessionUI()));
        sessionTimer.setCycleCount(Timeline.INDEFINITE);
        sessionTimer.play();
    }

    public Pane getView() {
        return root;
    }

    /**
     * Called when background polling detects remote changes and vaults have been reloaded.
     * Reloads cloud account config from the updated vault and refreshes the current view.
     */
    public void onVaultReloaded() {
        try {
            loadAwsConfigFromVault();
            if (cloudAccountSelector != null) {
                cloudAccountSelector.refresh();
            }
            refreshCurrentView();
            log.info("UI refreshed after remote vault sync");
        } catch (Exception e) {
            log.warn("Failed to refresh UI after vault reload", e);
        }
    }

    /**
     * Cleanup: end all cloud sessions and wipe credentials from memory.
     * Called on app shutdown and by JVM shutdown hook.
     */
    public void cleanup() {
        if (cloudAccountRegistry != null) {
            cloudAccountRegistry.endAllSessions();
        }
        if (cloudAccountSelector != null) {
            cloudAccountSelector.stopTimer();
        }
        backgroundExecutor.shutdown(30);
        log.info("MainController cleanup: all sessions ended, credentials wiped, executor shut down");
    }

    private void buildUI() {
        root = new BorderPane();

        // Top section: accent ribbon + Global Progress Bar + Top Navigation
        VBox topSection = new VBox(0);
        GlobalProgressBar progressBar = GlobalProgressBar.getInstance();
        // Slim multi-stop gradient accent at the very top (blue → purple → pink → amber)
        Region topAccent = new Region();
        topAccent.getStyleClass().add("top-bar-accent");
        // Admin impersonation banner — hidden unless an admin is acting on behalf of a user
        com.agency.mtacontrol.ui.components.diagnostics.ImpersonationBanner impBanner =
                new com.agency.mtacontrol.ui.components.diagnostics.ImpersonationBanner();
        // Unread notification banner — shown once per login when user has
        // unread admin-action notifications, hidden once dismissed or marked read
        com.agency.mtacontrol.ui.components.notifications.UnreadNotificationBanner unreadBanner =
                new com.agency.mtacontrol.ui.components.notifications.UnreadNotificationBanner();
        topSection.getChildren().addAll(topAccent, impBanner, unreadBanner, progressBar, buildTopNav());
        root.setTop(topSection);

        // Left sidebar - wrapped in ScrollPane to handle overflow
        VBox sideNavContent = buildSideNav();
        this.sideNavScroll = new ScrollPane(sideNavContent);
        sideNavScroll.setFitToWidth(true);
        sideNavScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sideNavScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        sideNavScroll.getStyleClass().addAll("side-nav", "scroll-transparent");
        sideNavScroll.setMinWidth(240);
        sideNavScroll.setMaxWidth(240);
        root.setLeft(sideNavScroll);

        // Breadcrumb + Content area
        breadcrumbNav = new BreadcrumbNav();
        breadcrumbNav.setPath("Dashboard");

        contentArea = new StackPane();
        contentArea.getStyleClass().add("content-area");

        buildAccountContextBar();

        // Wrap the breadcrumb in a row that also hosts a universal "Detach"
        // button + the Windows menu, so every navigated view picks up
        // multi-window support automatically.
        breadcrumbDetachBtn = new Button("Detach");
        FontIcon detachIcon = new FontIcon(FontAwesomeSolid.EXTERNAL_LINK_ALT);
        detachIcon.setIconSize(11);
        breadcrumbDetachBtn.setGraphic(detachIcon);
        breadcrumbDetachBtn.getStyleClass().addAll("button", "button-ghost");
        breadcrumbDetachBtn.setTooltip(new Tooltip("Open this view in a new window"));
        breadcrumbDetachBtn.setVisible(false);
        breadcrumbDetachBtn.setManaged(false);
        breadcrumbDetachBtn.setOnAction(e -> {
            if (currentDetachId != null && currentDetachFactory != null) {
                javafx.stage.Window owner = contentArea.getScene() != null
                        ? contentArea.getScene().getWindow() : null;
                com.agency.mtacontrol.ui.DetachableView.open(
                        currentDetachId, currentDetachTitle, currentDetachFactory, owner);
            }
        });

        breadcrumbWindowsMenu = buildWindowsMenu();

        // Colored dot that mirrors the active section's category color.
        breadcrumbSectionDot = new Region();
        breadcrumbSectionDot.setMinSize(10, 10);
        breadcrumbSectionDot.setMaxSize(10, 10);
        breadcrumbSectionDot.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-background-radius: 5;");
        HBox.setMargin(breadcrumbSectionDot, new Insets(0, 0, 0, AppTheme.SPACING_SM));

        // (TaskTrayBar removed — minimized dialogs + running operations now
        // live in the unified ActivityCenterPanel at the bottom/right/floating
        // dock. TaskTrayService is still the data model, consumed by the
        // Active tab's "Minimized" section.)

        Region breadcrumbSpacer = new Region();
        HBox.setHgrow(breadcrumbSpacer, Priority.ALWAYS);

        HBox breadcrumbRow = new HBox(AppTheme.SPACING_SM,
                breadcrumbSectionDot, breadcrumbNav, breadcrumbSpacer,
                breadcrumbWindowsMenu, breadcrumbDetachBtn);
        breadcrumbRow.setAlignment(Pos.CENTER_LEFT);
        breadcrumbRow.setPadding(new Insets(0, AppTheme.SPACING_SM, 0, 0));

        VBox centerContainer = new VBox(0);
        centerContainer.getChildren().addAll(breadcrumbRow, accountContextBar, contentArea);
        VBox.setVgrow(contentArea, Priority.ALWAYS);
        root.setCenter(centerContainer);

        // Bottom: just the slim Global Status Bar. The old persistent Activity
        // Center drawer was retired — it duplicated the Team Activity page and
        // fought for screen space. Quick-peek activity now lives in a popover
        // triggered from the status bar's activity chip; deep monitoring lives
        // on the dedicated Team Activity page.
        GlobalStatusBar globalStatusBar = new GlobalStatusBar();
        root.setBottom(globalStatusBar);

        com.agency.mtacontrol.ui.components.ActivityPopover activityPopover =
                new com.agency.mtacontrol.ui.components.ActivityPopover(this::showTeamActivity);
        globalStatusBar.setOnActivityChipClicked(source ->
                activityPopover.toggleAnchoredTo(source));

        // Initialize operation history persistence service
        OperationHistoryService.getInstance();

        // Initialize toast notification system
        ToastNotification.initialize(contentArea);

        // Initialize keyboard shortcut legend overlay
        shortcutLegend = new KeyboardShortcutLegend();
        contentArea.getChildren().add(shortcutLegend);

        // Initialize command palette (Ctrl+K)
        initCommandPalette();

        // Initialize keyboard shortcuts
        initializeKeyboardShortcuts();

        // Setup activity tracking for session timeout
        setupActivityTracking();

        // Setup session expiry handlers
        setupSessionExpiryHandlers();
    }

    private CommandPalette commandPalette;

    private void initCommandPalette() {
        List<CommandPalette.Command> commands = new ArrayList<>();
        commands.add(new CommandPalette.Command("Dashboard", "Navigation", FontAwesomeSolid.TACHOMETER_ALT, this::showDashboard, "Ctrl+1"));
        commands.add(new CommandPalette.Command("Email Health", "Navigation", FontAwesomeSolid.HEARTBEAT, this::showEmailHealth));
        commands.add(new CommandPalette.Command("Queue Monitor", "Navigation", FontAwesomeSolid.STREAM, this::showQueueMonitor));
        commands.add(new CommandPalette.Command("EC2 Instances", "AWS Cloud", FontAwesomeSolid.SERVER, this::showAwsInstances));
        commands.add(new CommandPalette.Command("Elastic IPs", "AWS Cloud", FontAwesomeSolid.NETWORK_WIRED, this::showAwsElasticIps));
        commands.add(new CommandPalette.Command("Spot Instances", "AWS Cloud", FontAwesomeSolid.BOLT, this::showAwsSpotInstances));
        commands.add(new CommandPalette.Command("Service Status", "PMTA", FontAwesomeSolid.HEARTBEAT, this::showPmtaStatus));
        commands.add(new CommandPalette.Command("Config Manager", "PMTA", FontAwesomeSolid.COGS, this::showPmtaConfigManager));
        commands.add(new CommandPalette.Command("DKIM & Signing", "PMTA", FontAwesomeSolid.KEY, this::showPmtaDkim));
        commands.add(new CommandPalette.Command("Queue Viewer", "PMTA", FontAwesomeSolid.LIST_ALT, this::showPmtaQueueViewer));
        commands.add(new CommandPalette.Command("DNS & PTR", "Operations", FontAwesomeSolid.GLOBE, this::showDnsManagement));
        commands.add(new CommandPalette.Command("DNS Records", "Operations", FontAwesomeSolid.DATABASE, this::showDnsRecordsManagement));
        commands.add(new CommandPalette.Command("Domain Health", "Operations", FontAwesomeSolid.SHIELD_ALT, this::showEmailHealth));
        commands.add(new CommandPalette.Command("DMARC Manager", "Operations", FontAwesomeSolid.CHECK_DOUBLE, this::showDmarcManager));
        commands.add(new CommandPalette.Command("SSH Credentials", "Operations", FontAwesomeSolid.LOCK, this::showSshCredentialManager));
        commands.add(new CommandPalette.Command("Personal Vault", "Security", FontAwesomeSolid.USER_SHIELD, this::showPersonalVault));
        commands.add(new CommandPalette.Command("Server Health", "Operations", FontAwesomeSolid.STETHOSCOPE, this::showServerHealthDashboard));
        commands.add(new CommandPalette.Command("About", "Help", FontAwesomeSolid.INFO_CIRCLE, this::showAboutDialog));

        // Add all registered operations as launchable commands.
        // Each operation gets a "Run: {title}" command that opens the runner.
        var reg = com.agency.mtacontrol.service.operation.OperationRegistry.instance();
        for (String opId : reg.listAll()) {
            try {
                var probe = reg.create(opId);
                if (probe == null || probe.getMetadata() == null) continue;
                var meta = probe.getMetadata();
                String category = "Run " + (meta.getCategory() != null ? meta.getCategory().toUpperCase() : "Operation");
                final String capturedId = opId;
                commands.add(new CommandPalette.Command(
                        "Run: " + meta.getTitle(),
                        category,
                        meta.getIcon() instanceof FontAwesomeSolid fas ? fas : FontAwesomeSolid.PLAY,
                        () -> {
                            var op = reg.create(capturedId);
                            if (op != null) {
                                com.agency.mtacontrol.service.operation.view.OperationLaunchSupport
                                        .launch(contentArea, op, null);
                            }
                        }));
            } catch (Exception ignored) {}
        }

        commandPalette = new CommandPalette(commands);
    }

    /**
     * Initialize keyboard shortcuts for power users.
     * Uses the existing KeyboardShortcutManager which is initialized in MtaControlApp.
     */
    /**
     * Apply a density mode CSS class to the scene root, replacing any existing density class.
     * Modes: "comfortable" | "compact" | "dense"
     */
    private void applyDensityModeToScene(String mode) {
        if (contentArea == null || contentArea.getScene() == null) return;
        var root = contentArea.getScene().getRoot();
        root.getStyleClass().removeAll("density-comfortable", "density-compact", "density-dense");
        if (mode != null && !mode.isBlank()) {
            root.getStyleClass().add("density-" + mode);
        }
    }

    /**
     * Wire sidebar nav items to display live badges for active operations and
     * unread notifications. Called after the dashboard is shown.
     */
    private void wireSidebarBadgeCounts() {
        OperationManager om = OperationManager.getInstance();
        if (om == null) return;

        // Bulk Operations badge: count of currently RUNNING operations visible to the current user
        Runnable updateBulkOpsBadge = () -> Platform.runLater(() -> {
            if (bulkOpsNav == null) return;
            long running = om.getOperationsForCurrentUser().stream()
                    .filter(op -> op.getStatus() == OperationManager.OperationStatus.RUNNING)
                    .count();
            if (running > 0) {
                bulkOpsNav.setBadge(String.valueOf(running), AppTheme.PRIMARY);
            } else {
                bulkOpsNav.clearBadge();
            }
        });

        // Audit Log badge: count of FAILED operations visible to the current user
        Runnable updateAuditBadge = () -> Platform.runLater(() -> {
            if (auditLogNav == null) return;
            long failed = om.getOperationsForCurrentUser().stream()
                    .filter(op -> op.getStatus() == OperationManager.OperationStatus.FAILED)
                    .count();
            if (failed > 0) {
                auditLogNav.setBadge(String.valueOf(failed), AppTheme.DANGER);
            } else {
                auditLogNav.clearBadge();
            }
        });

        // Combined refresh fired on every relevant change.
        Runnable refreshBoth = () -> {
            updateBulkOpsBadge.run();
            updateAuditBadge.run();
        };

        // Per-operation status listener: in-place RUNNING→FAILED/COMPLETED
        // transitions don't fire the ObservableList's change event, so without
        // this the badges would only refresh when ops are added/removed. The
        // previous implementation polled every 3 s as a workaround — we now
        // hook the status property directly. Listeners die with their op when
        // the op is GC'd, so removed ops don't leak.
        javafx.beans.value.ChangeListener<OperationManager.OperationStatus> statusListener =
                (obs, oldS, newS) -> refreshBoth.run();

        try {
            javafx.collections.ObservableList<OperationManager.Operation> ops =
                    om.getOperationsForCurrentUser();
            // Attach to ops already present at wire-up time.
            for (OperationManager.Operation op : ops) {
                op.statusProperty().addListener(statusListener);
            }
            ops.addListener((javafx.collections.ListChangeListener<OperationManager.Operation>) c -> {
                while (c.next()) {
                    for (OperationManager.Operation op : c.getAddedSubList()) {
                        op.statusProperty().addListener(statusListener);
                    }
                    for (OperationManager.Operation op : c.getRemoved()) {
                        op.statusProperty().removeListener(statusListener);
                    }
                }
                refreshBoth.run();
            });
        } catch (Exception ignored) {}

        // Initial population
        refreshBoth.run();
    }

    private void initializeKeyboardShortcuts() {
        KeyboardShortcutManager shortcuts = KeyboardShortcutManager.getInstance();

        // Refresh shortcut
        shortcuts.setRefreshAction(() -> {
            // Refresh current view
            if (contentArea.getChildren().size() > 0) {
                Node currentView = contentArea.getChildren().get(0);
                if (currentView.getUserData() instanceof Runnable refreshAction) {
                    refreshAction.run();
                } else {
                    // Default: refresh based on current navigation
                    refreshCurrentView();
                }
            }
        });

        // Command palette (Ctrl+K) and Sidebar toggle (Ctrl+B) — via scene event filter
        if (contentArea.getScene() != null) {
            contentArea.getScene().addEventFilter(KeyEvent.KEY_PRESSED, e -> {
                if (e.isControlDown() && e.getCode() == KeyCode.K) {
                    if (commandPalette != null) {
                        commandPalette.showCentered(contentArea.getScene().getWindow());
                    }
                    e.consume();
                } else if (e.isControlDown() && e.getCode() == KeyCode.B) {
                    if (sidebarCollapseIcon != null) {
                        toggleSidebar(sidebarCollapseIcon);
                    }
                    e.consume();
                }
            });
        }

        // Search shortcut
        shortcuts.setSearchAction(() -> {
            // Focus search field if available in current view
            contentArea.lookupAll(".search-field").stream()
                .filter(n -> n instanceof TextField)
                .findFirst()
                .ifPresent(n -> ((TextField) n).requestFocus());
        });

        // Select all shortcut
        shortcuts.setSelectAllAction(() -> {
            contentArea.lookupAll(".table-view").stream()
                .filter(n -> n instanceof TableView)
                .findFirst()
                .ifPresent(n -> ((TableView<?>) n).getSelectionModel().selectAll());
        });

        // Deselect shortcut (Escape)
        shortcuts.setEscapeAction(() -> {
            contentArea.lookupAll(".table-view").stream()
                .filter(n -> n instanceof TableView)
                .findFirst()
                .ifPresent(n -> ((TableView<?>) n).getSelectionModel().clearSelection());
        });

        // Help shortcut - toggle keyboard shortcut legend overlay
        shortcuts.setHelpAction(() -> {
            if (shortcutLegend != null) {
                shortcutLegend.toggle();
            }
        });

        // Copy shortcut (Ctrl+C) - copy selected table row's primary value
        shortcuts.setCopyAction(() -> {
            javafx.scene.Node focused = contentArea.getScene().getFocusOwner();
            if (focused instanceof javafx.scene.control.TableView<?> table) {
                @SuppressWarnings("unchecked")
                List<?> selectedItems = new ArrayList<>(table.getSelectionModel().getSelectedItems());
                if (!selectedItems.isEmpty()) {
                    StringBuilder sb = new StringBuilder();
                    for (Object item : selectedItems) {
                        if (item instanceof Server s) {
                            sb.append(s.getDisplayName()).append("\t")
                              .append(s.getId()).append("\t")
                              .append(s.getInstanceState() != null ? s.getInstanceState().name() : "").append("\t")
                              .append(s.getPrimaryPublicIp() != null ? s.getPrimaryPublicIp() : "").append("\t")
                              .append(s.getPrimaryPrivateIp() != null ? s.getPrimaryPrivateIp() : "").append("\n");
                        } else if (item instanceof IpAllocation ip) {
                            sb.append(ip.getPublicIp() != null ? ip.getPublicIp() : "").append("\t")
                              .append(ip.getPrivateIp() != null ? ip.getPrivateIp() : "").append("\t")
                              .append(ip.getAllocationId() != null ? ip.getAllocationId() : "").append("\t")
                              .append(ip.getReverseDnsRecord() != null ? ip.getReverseDnsRecord() : "").append("\n");
                        } else {
                            sb.append(item.toString()).append("\n");
                        }
                    }
                    copyToClipboard(sb.toString().stripTrailing());
                    int count = selectedItems.size();
                    ToastNotification.info("Copied " + count + (count == 1 ? " row" : " rows") + " to clipboard");
                }
            }
        });

        // Account switcher shortcut (Ctrl+Shift+A)
        shortcuts.setAction(KeyboardShortcutManager.ACTION_SWITCH_ACCOUNT, this::showQuickAccountSwitcher);

        log.debug("Keyboard shortcuts actions registered in MainController");
    }

    /**
     * Show a quick account switcher dialog triggered by Ctrl+Shift+A.
     */
    private void showQuickAccountSwitcher() {
        List<CloudAccount> accounts = cloudAccountRegistry.getVisibleAccounts();
        if (accounts.isEmpty()) {
            ToastNotification.warning("No cloud accounts configured");
            return;
        }

        ChoiceDialog<CloudAccount> dialog = new ChoiceDialog<>(
                cloudAccountRegistry.getActiveAccount(), accounts);
        dialog.setTitle("Switch Account");
        dialog.setHeaderText("Select account to switch to");
        dialog.setContentText("Account:");

        dialog.showAndWait().ifPresent(selected -> {
            if (!selected.equals(cloudAccountRegistry.getActiveAccount())) {
                cloudAccountRegistry.setActiveAccount(selected);
                openMFASessionDialogForAccount(selected);
            }
        });
    }

    /**
     * Refresh the current view based on active navigation.
     */
    private void refreshCurrentView() {
        GlobalProgressBar.getInstance().startOperation("Refreshing...");
        try {
            // Determine current view and refresh
            if (dashboardNav != null && dashboardNav.getStyleClass().contains("selected")) {
                showDashboard();
            } else if (awsInstancesNav != null && awsInstancesNav.getStyleClass().contains("selected")) {
                showAwsInstances();
            } else if (awsElasticIpsNav != null && awsElasticIpsNav.getStyleClass().contains("selected")) {
                showAwsElasticIps();
            } else if (azureVmsNav != null && azureVmsNav.getStyleClass().contains("selected")) {
                showAzureVms();
            } else if (azurePublicIpsNav != null && azurePublicIpsNav.getStyleClass().contains("selected")) {
                showAzurePublicIps();
            } else if (manualServersNav != null && manualServersNav.getStyleClass().contains("selected")) {
                showManualServers();
            }
            ToastNotification.success("View refreshed", 2000);
        } finally {
            GlobalProgressBar.getInstance().endOperation();
        }
    }

    /**
     * Setup activity tracking to prevent session timeout during active use.
     * Records activity on mouse clicks, key presses, and mouse movement.
     */
    private void setupActivityTracking() {
        // Track mouse clicks
        root.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_CLICKED, e -> {
            UserSession.getInstance().recordActivity();
        });

        // Track key presses
        root.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            UserSession.getInstance().recordActivity();
        });

        // Track significant mouse movement (throttled via movement threshold)
        final long[] lastMovementRecord = {0};
        root.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_MOVED, e -> {
            long now = System.currentTimeMillis();
            // Only record movement every 30 seconds to avoid excessive calls
            if (now - lastMovementRecord[0] > 30000) {
                lastMovementRecord[0] = now;
                UserSession.getInstance().recordActivity();
            }
        });

        log.debug("Activity tracking initialized for session timeout");
    }

    /**
     * Setup handlers for session expiry events.
     */
    private void setupSessionExpiryHandlers() {
        UserSession.getInstance().addSessionExpiryHandler(event -> {
            Platform.runLater(() -> {
                switch (event.getType()) {
                    case WARNING:
                        // Show warning toast
                        ToastNotification.warning(
                                "Session expires in " + event.getTimeRemaining().toMinutes() + " minutes",
                                10000
                        );
                        break;

                    case EXPIRED:
                        // Session expired - show alert and logout
                        DialogUtils.showWarning("Session Expired", "Your session has expired",
                                event.getMessage() + "\n\nYou will be logged out.");
                        handleSessionExpired();
                        break;

                    case INACTIVITY:
                        // Inactivity timeout - show alert and logout
                        DialogUtils.showWarning("Session Timeout", "Session ended due to inactivity",
                                event.getMessage() + "\n\nPlease log in again to continue.");
                        handleSessionExpired();
                        break;
                }
            });
        });

        log.debug("Session expiry handlers initialized");
    }

    /**
     * Handle session expiration - logout and return to login screen.
     */
    private void handleSessionExpired() {
        log.info("Handling session expiration - logging out user");

        // End both sessions
        sessionManager.endSession();
        UserSession.getInstance().endSession();

        // Drop per-user caches (workspace + personal vault) + AWS client
        // factories so the next login starts cold and doesn't inherit the
        // previous user's in-memory state.
        try { vaultService.invalidatePerUserCaches(); } catch (Exception ignored) {}
        invalidateAwsClientFactoryCache();

        // Call the logout handler if available
        if (onLogout != null) {
            onLogout.run();
        }
    }

    private HBox buildTopNav() {
        HBox topNav = new HBox();
        topNav.getStyleClass().add("top-nav");
        topNav.setAlignment(Pos.CENTER_LEFT);
        topNav.setSpacing(0);

        // === Logo Section — refined, compact ===
        HBox logoSection = new HBox(10);
        logoSection.setAlignment(Pos.CENTER_LEFT);
        logoSection.setPadding(new Insets(0, 16, 0, 18));

        // Logo icon — smaller 30x30, primary blue rounded square
        StackPane logoIconBox = new StackPane();
        logoIconBox.getStyleClass().add("logo-box");
        logoIconBox.setMinSize(30, 30);
        logoIconBox.setMaxSize(30, 30);

        FontIcon serverIcon = new FontIcon(FontAwesomeSolid.SERVER);
        serverIcon.setIconSize(14);
        serverIcon.setIconColor(Color.WHITE);
        logoIconBox.getChildren().add(serverIcon);

        Label appName = new Label("MTA Control");
        appName.getStyleClass().add("app-title");

        logoSection.getChildren().addAll(logoIconBox, appName);

        // === Divider between logo and cloud selector ===
        Region divider1 = new Region();
        divider1.setPrefWidth(1);
        divider1.setMinWidth(1);
        divider1.setPrefHeight(28);
        divider1.getStyleClass().add("separator-line-vertical");
        HBox divider1Wrap = new HBox(divider1);
        divider1Wrap.setAlignment(Pos.CENTER);
        divider1Wrap.setPadding(new Insets(0, 6, 0, 6));

        // === Cloud Account Selector (Multi-Account Support) ===
        cloudAccountSelector = new CloudAccountSelector(cloudAccountRegistry);
        cloudAccountSelector.setOnConnectRequest(this::openMFASessionDialogForAccount);
        cloudAccountSelector.setOnAddAccountRequest(this::openAddAccountDialog);
        cloudAccountSelector.setOnEditAccountRequest(this::openEditAccountDialog);
        cloudAccountSelector.setOnDeleteAccountRequest(this::deleteAccountWithConfirmation);
        cloudAccountSelector.setOnDisconnectRequest(account -> {
            if (account.getProvider() == CloudAccount.Provider.AWS) {
                AWSSessionManager sm = cloudAccountRegistry.getSessionManager(account);
                if (sm != null && sm.hasActiveSession()) {
                    if (ConfirmationDialog.showWarning("End AWS Session",
                            "End session for " + account.getDisplayName() + "?\n\nYou will need to re-authenticate with MFA.")) {
                        sm.endSession();
                        cloudAccountSelector.refresh();
                        updateAccountContextBar();
                        log.info("AWS session ended for account: {}", account.getAlias());
                    }
                }
            }
        });

        // === Header Search Bar ===
        TextField headerSearch = new TextField();
        headerSearch.setPromptText("\uD83D\uDD0D  Search or press Ctrl+K...");
        headerSearch.setPrefWidth(280);
        headerSearch.getStyleClass().add("styled-input");
        headerSearch.setFocusTraversable(false);
        headerSearch.setOnMouseClicked(e -> {
            if (commandPalette == null) initCommandPalette();
            commandPalette.showCentered(contentArea.getScene().getWindow());
        });
        headerSearch.setOnKeyPressed(e -> {
            if (commandPalette == null) initCommandPalette();
            commandPalette.showCentered(contentArea.getScene().getWindow());
            e.consume();
        });

        // === Spacer ===
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // === Sync Status Indicator ===
        if (s3SyncService != null) {
            syncStatusIndicator = new SyncStatusIndicator(s3SyncService);
            syncStatusIndicator.setOnMouseClicked(e -> {
                if (s3SyncService.getSyncState() == S3SyncService.SyncState.CONFLICT) {
                    // Show conflict dialog — fetchMetadata() is a network call to S3,
                    // so dispatch off the FX thread; open the dialog on success.
                    boolean canForcePush = UserSession.getInstance().hasPermission(Permission.TEAM_SYNC_FORCE_PUSH);
                    ToastNotification.info("Fetching remote sync state…");
                    CompletableFuture.supplyAsync(s3SyncService::fetchMetadata).whenComplete((meta, err) -> Platform.runLater(() -> {
                        if (err != null || meta == null) {
                            log.warn("Sync metadata fetch failed", err);
                            ToastNotification.error("Failed to fetch sync state: "
                                    + (err == null ? "no data" : err.getMessage()));
                            return;
                        }
                        var conflictDialog = new com.agency.mtacontrol.ui.components.SyncConflictDialog(meta, canForcePush);
                        var dResult = conflictDialog.showAndWait();
                        if (dResult.isPresent() && dResult.get() != null) {
                            handleSyncConflictAction(dResult.get());
                        }
                    }));
                    return;
                }
                if (s3SyncService.isSyncEnabled()) {
                    // Trigger manual sync
                    ToastNotification.info("Syncing with remote...");
                    java.util.concurrent.CompletableFuture.runAsync(() -> {
                        try {
                            byte[] vaultBytes = vaultService.getEncryptedVaultBytes();
                            byte[] usersBytes = userService.getEncryptedUsersVaultBytes();
                            String username = sessionManager.getCurrentUser() != null
                                    ? sessionManager.getCurrentUser().getUsername() : "unknown";
                            var result = s3SyncService.pushBoth(vaultBytes, usersBytes, username);
                            Platform.runLater(() -> {
                                if (result.isSuccess()) {
                                    ToastNotification.success("Synced successfully");
                                } else {
                                    ToastNotification.warning("Sync: " + result.message());
                                }
                            });
                        } catch (Exception ex) {
                            log.warn("Manual sync failed", ex);
                            Platform.runLater(() -> ToastNotification.error("Sync failed: " + ex.getMessage()));
                        }
                    });
                }
            });
        }

        // === User Section ===
        HBox userSection = buildUserSection();

        topNav.getChildren().addAll(
                logoSection,
                divider1Wrap,
                cloudAccountSelector,
                headerSearch,
                spacer
        );
        if (syncStatusIndicator != null) {
            HBox syncWrap = new HBox(syncStatusIndicator);
            syncWrap.setAlignment(Pos.CENTER);
            syncWrap.setPadding(new Insets(0, 8, 0, 0));
            topNav.getChildren().add(syncWrap);
        }

        // === Notification Bell ===
        FontIcon bellIcon = new FontIcon(FontAwesomeSolid.BELL);
        bellIcon.setIconSize(16);
        bellIcon.setIconColor(Color.web("rgba(255,255,255,0.7)"));
        StackPane bellBtn = new StackPane(bellIcon);
        bellBtn.setPadding(new Insets(6));
        bellBtn.getStyleClass().add("button-icon");
        Tooltip.install(bellBtn, new Tooltip("Your notifications — admin actions on your account"));

        // Shared popup instance — refreshes on each show
        com.agency.mtacontrol.ui.components.notifications.UserNotificationPopup userPopup =
                new com.agency.mtacontrol.ui.components.notifications.UserNotificationPopup();

        bellBtn.setOnMouseClicked(e -> {
            if (userPopup.isShowing()) {
                userPopup.hide();
                return;
            }
            userPopup.refresh();
            javafx.geometry.Bounds bounds = bellBtn.localToScreen(bellBtn.getBoundsInLocal());
            userPopup.show(bellBtn, bounds.getMinX() - 300, bounds.getMaxY() + 4);
            // Also mark toasts read — legacy behavior preserved
            ToastNotification.markAllRead();
        });

        // Unread badge — combines toast unread + per-user notification unread
        Label bellBadge = new Label();
        bellBadge.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-text-fill: white; -fx-font-size: 9px; " +
            "-fx-min-width: 16; -fx-min-height: 16; -fx-max-width: 20; -fx-max-height: 16; " +
            "-fx-background-radius: 8; -fx-alignment: center; -fx-padding: 0 4; -fx-font-weight: bold;");
        bellBadge.setVisible(false);
        bellBadge.setManaged(false);

        StackPane bellContainer = new StackPane(bellBtn, bellBadge);
        StackPane.setAlignment(bellBadge, javafx.geometry.Pos.TOP_RIGHT);

        // Update badge from both sources
        Runnable updateBellBadge = () -> {
            int toasts = ToastNotification.unreadCountProperty().get();
            long userNotifs = 0;
            try {
                String uname = UserSession.getInstance().getUsername();
                if (uname != null) {
                    userNotifs = com.agency.mtacontrol.service.notifications.UserNotificationService
                            .get().countUnread(uname);
                }
            } catch (Throwable ignored) {}
            int total = toasts + (int) userNotifs;
            if (total > 0) {
                bellBadge.setText(total > 99 ? "99+" : String.valueOf(total));
                bellBadge.setVisible(true);
                bellBadge.setManaged(true);
            } else {
                bellBadge.setVisible(false);
                bellBadge.setManaged(false);
            }
        };
        ToastNotification.unreadCountProperty().addListener((obs, old, val) -> updateBellBadge.run());

        // Poll per-user notifications periodically — writes can happen from
        // another session pushing to the same local file (e.g. after S3 sync)
        javafx.animation.Timeline userNotifPoll = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.seconds(20),
                        ev -> updateBellBadge.run()));
        userNotifPoll.setCycleCount(javafx.animation.Timeline.INDEFINITE);
        userNotifPoll.play();
        updateBellBadge.run();

        HBox bellWrap = new HBox(bellContainer);
        bellWrap.setAlignment(Pos.CENTER);
        bellWrap.setPadding(new Insets(0, 4, 0, 0));
        topNav.getChildren().add(bellWrap);

        // Divider before user section
        Region divider2 = new Region();
        divider2.setPrefWidth(1);
        divider2.setMinWidth(1);
        divider2.setPrefHeight(28);
        divider2.getStyleClass().add("separator-line-vertical");
        HBox divider2Wrap = new HBox(divider2);
        divider2Wrap.setAlignment(Pos.CENTER);
        divider2Wrap.setPadding(new Insets(0, 4, 0, 4));

        topNav.getChildren().addAll(divider2Wrap, userSection);

        return topNav;
    }

    /**
     * Builds the user section in the header.
     */
    private HBox buildUserSection() {
        User currentUser = sessionManager.getCurrentUser();

        // Clean user card — avatar + name/role + chevron, no separate badge
        HBox userCard = new HBox(10);
        userCard.getStyleClass().add("user-card");
        userCard.setAlignment(Pos.CENTER_LEFT);
        userCard.setCursor(javafx.scene.Cursor.HAND);

        // Avatar — 32px circle with gradient
        StackPane avatarContainer = new StackPane();
        javafx.scene.shape.Circle avatarBg = new javafx.scene.shape.Circle(16);
        boolean isAdmin = currentUser != null && currentUser.getRole() == User.Role.ADMIN;
        avatarBg.setFill(Color.web(isAdmin ? AppTheme.WARNING_DARK : AppTheme.PRIMARY));

        Label avatarLetter = new Label(currentUser != null ?
                currentUser.getUsername().substring(0, 1).toUpperCase() : "U");
        avatarLetter.setStyle("-fx-text-fill: white; -fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 700;");

        avatarContainer.getChildren().addAll(avatarBg, avatarLetter);

        // User info — name + role as subtitle
        VBox userInfo = new VBox(1);
        userInfo.setAlignment(Pos.CENTER_LEFT);

        Label userName = new Label(currentUser != null ? currentUser.getUsername() : "User");
        userName.getStyleClass().add("user-name");

        Label userRole = new Label(currentUser != null ? currentUser.getRole().getDisplayName() : "");
        userRole.getStyleClass().add("user-email");

        userInfo.getChildren().addAll(userName, userRole);

        // Chevron
        FontIcon dropdownIcon = new FontIcon(FontAwesomeSolid.CHEVRON_DOWN);
        dropdownIcon.setIconSize(9);
        dropdownIcon.setIconColor(Color.web("rgba(255,255,255,0.4)"));

        userCard.getChildren().addAll(avatarContainer, userInfo, dropdownIcon);

        // Create context menu for user card
        ContextMenu userContextMenu = new ContextMenu();

        MenuItem profileItem = new MenuItem("My Profile");
        profileItem.setGraphic(createMenuIcon(FontAwesomeSolid.USER));
        profileItem.setOnAction(e -> showProfileDialog());

        MenuItem securityItem = new MenuItem("Security Settings");
        securityItem.setGraphic(createMenuIcon(FontAwesomeSolid.LOCK));
        securityItem.setOnAction(e -> showSecurityDialog());

        MenuItem signOutItem = new MenuItem("Sign Out");
        signOutItem.setGraphic(createMenuIcon(FontAwesomeSolid.SIGN_OUT_ALT));
        signOutItem.setOnAction(e -> handleSignOut());

        userContextMenu.getItems().addAll(profileItem, securityItem, new SeparatorMenuItem(), signOutItem);

        userCard.setOnMouseClicked(e -> {
            if (!userContextMenu.isShowing()) {
                userContextMenu.show(userCard, e.getScreenX(), e.getScreenY());
            }
        });

        HBox userSection = new HBox(userCard);
        userSection.setAlignment(Pos.CENTER_LEFT);
        userSection.setPadding(new Insets(0, 14, 0, 0));
        return userSection;
    }

    /**
     * Creates an icon for menu items.
     */
    private FontIcon createMenuIcon(FontAwesomeSolid icon) {
        FontIcon menuIcon = new FontIcon(icon);
        menuIcon.setIconSize(12);
        menuIcon.setIconColor(Color.web(AppTheme.textSecondary()));
        return menuIcon;
    }

    /**
     * Builds AWS session controls shown in top nav.
     */
    private HBox buildAwsSessionControls() {
        // Main container card
        HBox sessionCard = new HBox(12);
        sessionCard.setAlignment(Pos.CENTER_LEFT);
        sessionCard.setStyle("-fx-background-color: " + AppTheme.NEUTRAL_DARK + "; -fx-background-radius: 6; -fx-padding: 10 16;");

        // AWS icon with orange background
        StackPane awsIconBox = new StackPane();
        awsIconBox.setStyle("-fx-background-color: " + AppTheme.WARNING + "; -fx-background-radius: 4;");
        awsIconBox.setMinSize(28, 28);
        awsIconBox.setMaxSize(28, 28);

        FontIcon cloudIcon = new FontIcon(FontAwesomeSolid.CLOUD);
        cloudIcon.setIconSize(14);
        cloudIcon.setIconColor(Color.WHITE);
        awsIconBox.getChildren().add(cloudIcon);

        // Status section
        VBox statusSection = new VBox(2);
        statusSection.setAlignment(Pos.CENTER_LEFT);

        Label awsLabel = new Label("AWS Session");
        awsLabel.setStyle("-fx-text-fill: #FFFFFF; -fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-font-weight: bold;");

        HBox statusRow = new HBox(6);
        statusRow.setAlignment(Pos.CENTER_LEFT);

        // Status indicator dot
        awsSessionIndicator = new javafx.scene.shape.Circle(4);
        awsSessionIndicator.setFill(Color.web(AppTheme.textTertiary()));

        awsSessionStatus = new Label("Disconnected");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(awsSessionStatus, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.TERTIARY); awsSessionStatus.getStyleClass().add("label-helper");

        statusRow.getChildren().addAll(awsSessionIndicator, awsSessionStatus);
        statusSection.getChildren().addAll(awsLabel, statusRow);

        // Session button
        awsSessionBtn = new Button("Connect");
        awsSessionBtn.setStyle("-fx-background-color: " + AppTheme.WARNING + "; -fx-text-fill: #232F3E; " +
                "-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: bold; -fx-padding: 8 20; " +
                "-fx-background-radius: 4; -fx-cursor: hand;");

        FontIcon lockIcon = new FontIcon(FontAwesomeSolid.LOCK);
        lockIcon.setIconSize(11);
        lockIcon.setIconColor(Color.web(AppTheme.BG_DARK));
        awsSessionBtn.setGraphic(lockIcon);
        awsSessionBtn.setGraphicTextGap(6);

        awsSessionBtn.setOnMouseEntered(e -> {
            if (!hasActiveAwsSession()) {
                awsSessionBtn.setStyle("-fx-background-color: " + AppTheme.WARNING_DARK + "; -fx-text-fill: white; " +
                        "-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: bold; -fx-padding: 8 20; " +
                        "-fx-background-radius: 4; -fx-cursor: hand;");
            }
        });
        awsSessionBtn.setOnMouseExited(e -> updateAwsSessionUI());
        awsSessionBtn.setOnAction(e -> handleAwsSessionAction());

        sessionCard.getChildren().addAll(awsIconBox, statusSection, awsSessionBtn);

        HBox wrapper = new HBox(sessionCard);
        wrapper.setAlignment(Pos.CENTER_LEFT);
        wrapper.setPadding(new Insets(0, 0, 0, 8));

        updateAwsSessionUI();

        return wrapper;
    }

    /**
     * Updates AWS session button and status based on session state.
     */
    private void updateAwsSessionUI() {
        // Guard against null UI elements (can happen if timer fires before UI is initialized)
        if (awsSessionBtn == null || awsSessionStatus == null) {
            return;
        }

        User currentUser = sessionManager.getCurrentUser();
        boolean canStartSession = currentUser != null && currentUser.hasPermission(User.Permission.START_AWS_SESSION);

        if (!awsSessionManager.isConfigured()) {
            // Not configured - show setup option for admins only
            awsSessionBtn.setText("Setup");
            awsSessionBtn.setVisible(currentUser != null && currentUser.hasPermission(User.Permission.CONFIGURE_AWS));
            awsSessionBtn.setStyle("-fx-background-color: " + AppTheme.NEUTRAL + "; -fx-text-fill: white; " +
                    "-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: bold; -fx-padding: 8 20; " +
                    "-fx-background-radius: 4; -fx-cursor: hand;");

            awsSessionStatus.setText("Not configured");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(awsSessionStatus, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.TERTIARY); awsSessionStatus.getStyleClass().add("label-helper");

            if (awsSessionIndicator != null) {
                awsSessionIndicator.setFill(Color.web(AppTheme.textTertiary()));
            }

            FontIcon icon = new FontIcon(FontAwesomeSolid.COG);
            icon.setIconSize(11);
            icon.setIconColor(Color.WHITE);
            awsSessionBtn.setGraphic(icon);
            awsSessionBtn.setGraphicTextGap(6);

        } else if (hasActiveAwsSession()) {
            // Active session — use registry session time if available, fall back to legacy
            java.time.Duration remaining = cloudAccountRegistry.getActiveSessionRemainingTime();
            if (remaining.isZero()) {
                remaining = awsSessionManager.getRemainingSessionTime();
            }
            String timeStr = formatDuration(remaining);

            awsSessionBtn.setText("End Session");
            awsSessionBtn.setVisible(canStartSession);
            awsSessionBtn.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-text-fill: white; " +
                    "-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: bold; -fx-padding: 8 20; " +
                    "-fx-background-radius: 4; -fx-cursor: hand;");

            FontIcon icon = new FontIcon(FontAwesomeSolid.POWER_OFF);
            icon.setIconSize(11);
            icon.setIconColor(Color.WHITE);
            awsSessionBtn.setGraphic(icon);
            awsSessionBtn.setGraphicTextGap(6);

            // Status with remaining time
            awsSessionStatus.setText("Active • " + timeStr);

            // Color and indicator based on time remaining
            if (remaining.toMinutes() <= 10) {
                awsSessionStatus.setStyle("-fx-text-fill: #FFA726; -fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-font-weight: bold;");
                if (awsSessionIndicator != null) {
                    awsSessionIndicator.setFill(Color.web(AppTheme.WARNING));
                }
            } else {
                awsSessionStatus.setStyle("-fx-text-fill: #4CAF50; -fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-font-weight: bold;");
                if (awsSessionIndicator != null) {
                    awsSessionIndicator.setFill(Color.web(AppTheme.SUCCESS));
                }
            }

        } else {
            // No active session but configured
            awsSessionBtn.setText("Connect");
            awsSessionBtn.setVisible(canStartSession);
            awsSessionBtn.setStyle("-fx-background-color: " + AppTheme.WARNING + "; -fx-text-fill: #232F3E; " +
                    "-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: bold; -fx-padding: 8 20; " +
                    "-fx-background-radius: 4; -fx-cursor: hand;");

            FontIcon icon = new FontIcon(FontAwesomeSolid.LOCK);
            icon.setIconSize(11);
            icon.setIconColor(Color.web(AppTheme.BG_DARK));
            awsSessionBtn.setGraphic(icon);
            awsSessionBtn.setGraphicTextGap(6);

            awsSessionStatus.setText("Disconnected");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(awsSessionStatus, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.TERTIARY); awsSessionStatus.getStyleClass().add("label-helper");

            if (awsSessionIndicator != null) {
                awsSessionIndicator.setFill(Color.web(AppTheme.textTertiary()));
            }
        }
    }

    /**
     * Handles AWS session button click.
     * Routes through the registry's session manager so sessions are persisted to encrypted cache.
     */
    private void handleAwsSessionAction() {
        User currentUser = sessionManager.getCurrentUser();

        // Use registry's active account for session management
        CloudAccount activeAccount = cloudAccountRegistry.getActiveAccount();
        AWSSessionManager activeSessionManager = activeAccount != null
                ? cloudAccountRegistry.getSessionManager(activeAccount) : null;

        boolean isConfigured = (activeSessionManager != null && activeSessionManager.isConfigured())
                || awsSessionManager.isConfigured();

        if (!isConfigured) {
            // Open IAM config dialog (Admin only)
            if (currentUser != null && currentUser.hasPermission(User.Permission.CONFIGURE_AWS)) {
                openIAMConfigDialog();
            }
        } else if (hasActiveAwsSession()) {
            // End session — use registry session manager if available
            if (ConfirmationDialog.showWarning("End AWS Session",
                    "End current AWS session?\n\nYou will need to re-authenticate with MFA to start a new session.")) {
                if (activeSessionManager != null && activeSessionManager.hasActiveSession()) {
                    activeSessionManager.endSession();
                } else {
                    awsSessionManager.endSession();
                }
                updateAwsSessionUI();
                updateAccountContextBar();
                log.info("AWS session ended by user");
            }
        } else {
            // Start new session — route through registry for session caching
            if (activeAccount != null && activeSessionManager != null) {
                openAwsSessionDialog(activeAccount);
            } else {
                openMFASessionDialogLegacy();
            }
        }
    }

    /**
     * Opens MFA session dialog using the legacy session manager.
     * Fallback only — prefers openAwsSessionDialog(account) for session caching.
     */
    private void openMFASessionDialogLegacy() {
        MFASessionDialog dialog = new MFASessionDialog(awsSessionManager);
        dialog.showAndWait().ifPresent(result -> {
            if (result != null && result.isSuccess()) {
                updateAwsSessionUI();
                log.info("AWS session started successfully (legacy path)");

                // Register workflow node executors now that we have an active AWS session
                registerWorkflowNodeExecutors();
            }
        });

        // Also update UI if session became active (user clicked Continue)
        if (hasActiveAwsSession()) {
            updateAwsSessionUI();
            registerWorkflowNodeExecutors();
        }
    }

    /**
     * Opens connection dialog for a specific cloud account.
     * Handles both AWS (MFA) and Azure (Service Principal) authentication.
     */
    private void openMFASessionDialogForAccount(CloudAccount account) {
        if (account == null) return;

        // Verify user can access this account
        UserLicense license = UserSession.getInstance().getCurrentLicense();
        if (license != null && license.getAllowedAccountIds() != null && !license.getAllowedAccountIds().isEmpty()
                && !license.canAccessAccount(account.getId())) {
            ToastNotification.warning("You don't have access to this account");
            return;
        }

        if (account.getProvider() == CloudAccount.Provider.AWS) {
            openAwsSessionDialog(account);
        } else if (account.getProvider() == CloudAccount.Provider.AZURE) {
            openAzureConnectionDialog(account);
        }
    }

    /**
     * Opens AWS MFA session dialog for an AWS account.
     */
    private void openAwsSessionDialog(CloudAccount account) {
        AWSSessionManager sessionManager = cloudAccountRegistry.getSessionManager(account);
        if (sessionManager == null) {
            log.error("No session manager found for AWS account: {}", account.getAlias());
            return;
        }

        MFASessionDialog dialog = new MFASessionDialog(sessionManager, account.getAlias(), account.getRoles());
        dialog.showAndWait().ifPresent(result -> {
            if (result != null && result.isSuccess()) {
                log.info("AWS session started for account: {}", account.getAlias());

                // If this account becomes the active account's session manager, register executors
                if (account.equals(cloudAccountRegistry.getActiveAccount())) {
                    registerWorkflowNodeExecutorsForAccount(account);
                }
            }
        });

        // Also check if session became active
        if (sessionManager.hasActiveSession() && account.equals(cloudAccountRegistry.getActiveAccount())) {
            registerWorkflowNodeExecutorsForAccount(account);
        }

        // Update account context bar to reflect session state
        updateAccountContextBar();
    }

    /**
     * Opens Azure connection dialog for an Azure account.
     */
    private void openAzureConnectionDialog(CloudAccount account) {
        AzureCredentialsManager credentialsManager = cloudAccountRegistry.getAzureCredentialsManager(account);
        if (credentialsManager == null) {
            log.error("No credentials manager found for Azure account: {}", account.getAlias());
            return;
        }

        AzureConnectionDialog dialog = new AzureConnectionDialog(credentialsManager, account);
        dialog.showAndWait().ifPresent(result -> {
            if (result != null && result.isSuccess()) {
                log.info("Azure connection established for account: {}", account.getAlias());

                // Register executors for Azure account if active
                if (account.equals(cloudAccountRegistry.getActiveAccount())) {
                    registerWorkflowNodeExecutorsForAzureAccount(account);
                }
            }
        });

        // Also check if connected
        if (credentialsManager.isConfigured() && account.equals(cloudAccountRegistry.getActiveAccount())) {
            registerWorkflowNodeExecutorsForAzureAccount(account);
        }
    }

    /**
     * Register workflow node executors for an Azure account.
     */
    private void registerWorkflowNodeExecutorsForAzureAccount(CloudAccount account) {
        try {
            // Azure doesn't use AWSClientFactory, so we may need a different approach
            // For now, log the action - Azure executors can be added later
            log.info("Azure workflow node executors would be registered for account: {}", account.getAlias());
            // TODO: Implement Azure-specific workflow executors if needed
        } catch (Exception e) {
            log.error("Failed to register Azure workflow node executors for account: {}", account.getAlias(), e);
        }
    }

    /**
     * Opens dialog to add a new cloud account.
     */
    private void openAddAccountDialog() {
        if (!PermissionGuard.executeIfPermitted(Permission.CREDENTIALS_MANAGE, "add cloud accounts", () -> {})) return;
        // Conflict check: make sure we're not editing on top of a stale view
        if (!com.agency.mtacontrol.ui.components.diagnostics.VaultConflictPrompt
                .checkAndWarnIfStale(vaultService, "add a cloud account")) return;

        // Serialize concurrent add-cloud-account attempts across admins.
        Window owner = sideNav.getScene() != null ? sideNav.getScene().getWindow() : null;
        com.agency.mtacontrol.service.sync.ResourceLockService.Lease lease = null;
        if (com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) {
            lease = com.agency.mtacontrol.ui.components.diagnostics.LockedEditGuard
                    .acquireOrPrompt(owner, "cloud-account-add", 300, "Add cloud account");
            if (lease == null) return;
        }
        try {
            List<String> profiles = getAwsProfiles();
            AddCloudAccountDialog dialog = new AddCloudAccountDialog(profiles);

            dialog.showAndWait().ifPresent(account -> {
                if (account != null) {
                    cloudAccountRegistry.addAccount(account);
                    UserSession.getInstance().audit(UserSession.AuditAction.CREDENTIAL_ADD,
                            "Cloud account added: " + account.getAlias() + " (" + account.getProvider() + ")");
                    log.info("Added cloud account: {}", account.getAlias());

                    // Prompt to connect immediately
                    openMFASessionDialogForAccount(account);
                }
            });
        } finally {
            if (lease != null) lease.release();
        }
    }

    /**
     * Opens dialog to edit an existing cloud account.
     */
    private void openEditAccountDialog(CloudAccount account) {
        if (!PermissionGuard.executeIfPermitted(Permission.CREDENTIALS_MANAGE, "edit cloud accounts", () -> {})) return;
        if (!com.agency.mtacontrol.ui.components.diagnostics.VaultConflictPrompt
                .checkAndWarnIfStale(vaultService, "edit this cloud account")) return;

        // Per-account lock so two admins editing different accounts don't
        // serialize against each other, but two admins editing the same
        // account do.
        Window owner = sideNav.getScene() != null ? sideNav.getScene().getWindow() : null;
        String accountId = account != null && account.getAlias() != null ? account.getAlias() : "unknown";
        com.agency.mtacontrol.service.sync.ResourceLockService.Lease lease = null;
        if (com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) {
            lease = com.agency.mtacontrol.ui.components.diagnostics.LockedEditGuard
                    .acquireOrPrompt(owner, "cloud-account:" + accountId, 300,
                            "cloud account '" + accountId + "'");
            if (lease == null) return;
        }
        try {
            List<String> profiles = getAwsProfiles();
            AddCloudAccountDialog dialog = new AddCloudAccountDialog(account, profiles);

            dialog.showAndWait().ifPresent(updated -> {
                if (updated != null) {
                    cloudAccountRegistry.updateAccount(updated);
                    cloudAccountSelector.refresh();
                    UserSession.getInstance().audit(UserSession.AuditAction.CREDENTIAL_UPDATE,
                            "Cloud account updated: " + updated.getAlias() + " (" + updated.getProvider() + ")");
                    log.info("Updated cloud account: {}", updated.getAlias());
                }
            });
        } finally {
            if (lease != null) lease.release();
        }
    }

    /**
     * Deletes a cloud account after confirmation.
     */
    private void deleteAccountWithConfirmation(CloudAccount account) {
        if (!PermissionGuard.executeIfPermitted(Permission.CREDENTIALS_MANAGE, "delete cloud accounts", () -> {})) return;
        if (!com.agency.mtacontrol.ui.components.diagnostics.VaultConflictPrompt
                .checkAndWarnIfStale(vaultService, "delete cloud account '" + account.getAlias() + "'")) return;
        if (ConfirmationDialog.showDanger("Remove Account",
                "Remove '" + account.getAlias() + "'?\n\n" +
                "This will:\n" +
                "\u2022 End any active AWS session\n" +
                "\u2022 Remove stored credentials from vault\n" +
                "\u2022 De-register workflow executors\n\n" +
                "This action cannot be undone.")) {
            AWSSessionManager sm = cloudAccountRegistry.getSessionManager(account);
            if (sm != null && sm.hasActiveSession()) {
                sm.endSession();
            }
            cloudAccountRegistry.removeAccount(account);
            cloudAccountSelector.refresh();
            UserSession.getInstance().audit(UserSession.AuditAction.CREDENTIAL_REMOVE,
                    "Cloud account removed: " + account.getAlias() + " (" + account.getProvider() + ")");
            log.info("Removed cloud account: {}", account.getAlias());
        }
    }

    /**
     * Register workflow node executors for a specific account.
     */
    private void registerWorkflowNodeExecutorsForAccount(CloudAccount account) {
        try {
            AWSSessionManager accountSessionManager = cloudAccountRegistry.getSessionManager(account);
            if (accountSessionManager != null) {
                AWSClientFactory awsClientFactory = new AWSClientFactory(accountSessionManager);
                workflowService.registerNodeExecutors(vaultService, awsClientFactory);
                log.info("Workflow node executors registered for account: {}", account.getAlias());
            }
        } catch (Exception e) {
            log.error("Failed to register workflow node executors for account: {}", account.getAlias(), e);
        }
    }

    /**
     * Register workflow node executors for AWS, DNS, and SSH operations.
     */
    private void registerWorkflowNodeExecutors() {
        try {
            AWSClientFactory awsClientFactory = createActiveClientFactory();
            workflowService.registerNodeExecutors(vaultService, awsClientFactory);
            log.info("Workflow node executors registered successfully");
        } catch (Exception e) {
            log.error("Failed to register workflow node executors", e);
        }
    }

    /**
     * Opens IAM configuration dialog (Admin only).
     */
    private void openIAMConfigDialog() {
        if (!PermissionGuard.executeIfPermitted(Permission.CREDENTIALS_MANAGE, "manage AWS IAM configuration", () -> {})) return;
        // Get available AWS profiles
        List<String> profiles = getAwsProfiles();

        AWSIAMConfigDialog dialog = new AWSIAMConfigDialog(awsSessionManager, profiles);

        // Pre-populate credential mode from vault config
        try {
            var vault = vaultService.getCurrentVault();
            if (vault != null) {
                var awsConfig = vault.getAwsConfig();
                dialog.setInitialCredentialMode(
                        awsConfig.getCredentialMode(),
                        awsConfig.getAccessKeyId(),
                        awsConfig.getSecretAccessKey());
            }
        } catch (Exception e) {
            log.debug("Could not pre-populate credential mode", e);
        }

        dialog.showAndWait().ifPresent(manager -> {
            // Save credential mode and keys to vault
            saveAwsConfigToVault(dialog.getCredentialMode(),
                    dialog.getAccessKeyId(), dialog.getSecretAccessKey());
            updateAwsSessionUI();
            log.info("AWS IAM configuration updated and saved to vault");
        });
    }

    /**
     * Shows the change master password dialog.
     */
    private void showChangePasswordDialog() {
        Dialog<Boolean> dialog = new Dialog<>();
        dialog.setTitle("Change My Password");
        dialog.setHeaderText(null);
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        DialogPane dialogPane = dialog.getDialogPane();
        dialogPane.getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialogPane.setPrefWidth(450);

        VBox content = new VBox(0);
        content.getStyleClass().add("bg-surface");

        // Header
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(16, 20, 16, 20));
        header.getStyleClass().add("dialog-header");

        FontIcon lockIcon = new FontIcon(FontAwesomeSolid.LOCK);
        lockIcon.setIconSize(24);
        lockIcon.setIconColor(Color.web(AppTheme.WARNING));

        VBox headerText = new VBox(2);
        Label titleLabel = new Label("Change My Password");
        titleLabel.getStyleClass().add("label-title");
        Label subtitleLabel = new Label("Update your login password");
        subtitleLabel.getStyleClass().add("label-caption");
        headerText.getChildren().addAll(titleLabel, subtitleLabel);

        header.getChildren().addAll(lockIcon, headerText);
        content.getChildren().add(header);

        // Form
        VBox form = new VBox(16);
        form.setPadding(new Insets(20));

        PasswordField currentPassField = new PasswordField();
        currentPassField.setPromptText("Enter current password");
        currentPassField.getStyleClass().add("styled-input");

        PasswordField newPassField = new PasswordField();
        newPassField.setPromptText("Enter new password");
        newPassField.getStyleClass().add("styled-input");

        PasswordField confirmPassField = new PasswordField();
        confirmPassField.setPromptText("Confirm new password");
        confirmPassField.getStyleClass().add("styled-input");

        form.getChildren().addAll(
                createPasswordFormField("Current Password *", currentPassField),
                createPasswordFormField("New Password *", newPassField),
                createPasswordFormField("Confirm New Password *", confirmPassField)
        );

        content.getChildren().add(form);
        dialogPane.setContent(content);

        // Style buttons
        Button okBtn = (Button) dialogPane.lookupButton(ButtonType.OK);
        okBtn.setText("Change Password");
        okBtn.getStyleClass().addAll("button", "button-primary");

        Button cancelBtn = (Button) dialogPane.lookupButton(ButtonType.CANCEL);
        cancelBtn.getStyleClass().addAll("button", "button-ghost");

        // Validation
        okBtn.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String currentPass = currentPassField.getText();
            String newPass = newPassField.getText();
            String confirmPass = confirmPassField.getText();

            if (currentPass.isEmpty() || newPass.isEmpty() || confirmPass.isEmpty()) {
                event.consume();
                ToastNotification.error("All fields are required");
                return;
            }

            if (newPass.length() < 8) {
                event.consume();
                ToastNotification.error("New password must be at least 8 characters");
                return;
            }

            if (!newPass.equals(confirmPass)) {
                event.consume();
                ToastNotification.error("New passwords do not match");
                return;
            }

            try {
                // Get current user
                com.agency.mtacontrol.model.User currentUser = sessionManager.getCurrentUser();
                if (currentUser == null) {
                    event.consume();
                    ToastNotification.error("No active session");
                    return;
                }

                // Verify current password
                java.util.Optional<com.agency.mtacontrol.model.User> verified =
                        userService.authenticate(currentUser.getUsername(), currentPass.toCharArray());
                if (verified.isEmpty()) {
                    event.consume();
                    ToastNotification.error("Current password is incorrect");
                    return;
                }

                // Change the user's login password
                userService.changeUserPassword(currentUser.getId(), newPass.toCharArray());
                ToastNotification.success("Password changed successfully");
            } catch (Exception e) {
                event.consume();
                log.error("Failed to change password", e);
                ToastNotification.error("Failed to change password: " + e.getMessage());
            }
        });

        dialog.setResultConverter(buttonType -> buttonType == ButtonType.OK);
        dialog.showAndWait();
    }

    private VBox createPasswordFormField(String labelText, PasswordField field) {
        VBox container = new VBox(4);
        Label label = new Label(labelText);
        label.getStyleClass().add("label-field");
        container.getChildren().addAll(label, field);
        return container;
    }

    /**
     * Gets available AWS profiles from credentials file.
     */
    private List<String> getAwsProfiles() {
        // Read from ~/.aws/credentials
        java.nio.file.Path credentialsPath = java.nio.file.Paths.get(
                System.getProperty("user.home"), ".aws", "credentials");

        List<String> profiles = new java.util.ArrayList<>();
        profiles.add("default");

        try {
            if (java.nio.file.Files.exists(credentialsPath)) {
                java.util.List<String> lines = java.nio.file.Files.readAllLines(credentialsPath);
                for (String line : lines) {
                    line = line.trim();
                    if (line.startsWith("[") && line.endsWith("]")) {
                        String profile = line.substring(1, line.length() - 1);
                        if (!profiles.contains(profile)) {
                            profiles.add(profile);
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Could not read AWS profiles", e);
        }

        return profiles;
    }

    private String formatDuration(java.time.Duration duration) {
        long hours = duration.toHours();
        long minutes = duration.toMinutesPart();

        if (hours > 0) {
            return hours + "h " + minutes + "m";
        } else {
            return minutes + "m";
        }
    }

    /**
     * Format auto-lock minutes to display string.
     */
    private String formatAutoLockMinutes(int minutes) {
        if (minutes <= 0 || minutes >= 9999) {
            return "Never";
        } else if (minutes < 60) {
            return minutes + " minutes";
        } else if (minutes == 60) {
            return "1 hour";
        } else if (minutes % 60 == 0) {
            return (minutes / 60) + " hours";
        } else {
            return minutes + " minutes";
        }
    }

    /**
     * Parse auto-lock display string to minutes.
     */
    private int parseAutoLockMinutes(String value) {
        if (value == null || value.equals("Never")) {
            return 9999; // Effectively never
        }
        try {
            if (value.endsWith(" minutes")) {
                return Integer.parseInt(value.replace(" minutes", ""));
            } else if (value.equals("1 hour")) {
                return 60;
            } else if (value.endsWith(" hours")) {
                return Integer.parseInt(value.replace(" hours", "")) * 60;
            }
        } catch (NumberFormatException e) {
            log.warn("Failed to parse auto-lock value: {}", value);
        }
        return 480; // Default 8 hours
    }

    private String getRoleBadgeColor(User user) {
        if (user == null) return "#545b64";
        return switch (user.getRole()) {
            case ADMIN -> AppTheme.DANGER;  // Red for admin
            case OPERATOR -> "#0073bb";  // Blue for operator
            case VIEWER -> "#545b64";  // Gray for viewer
        };
    }

    private VBox buildSideNav() {
        sideNav = new VBox(8);
        sideNav.getStyleClass().add("side-nav");
        sideNav.setPadding(new Insets(12, 8, 12, 8));

        // Sidebar collapse toggle
        HBox collapseToggle = new HBox();
        collapseToggle.setAlignment(Pos.CENTER_RIGHT);
        collapseToggle.setPadding(new Insets(0, 4, 4, 4));
        sidebarCollapseIcon = new FontIcon(FontAwesomeSolid.ANGLE_DOUBLE_LEFT);
        sidebarCollapseIcon.setIconSize(14);
        sidebarCollapseIcon.setIconColor(Color.web(AppTheme.NEUTRAL));
        Label collapseLabel = new Label();
        collapseLabel.setGraphic(sidebarCollapseIcon);
        collapseLabel.setCursor(javafx.scene.Cursor.HAND);
        collapseLabel.setTooltip(new Tooltip("Collapse sidebar (Ctrl+B)"));
        collapseLabel.setOnMouseClicked(e -> toggleSidebar(sidebarCollapseIcon));
        collapseLabel.setOnMouseEntered(e -> sidebarCollapseIcon.setIconColor(Color.web(AppTheme.PRIMARY)));
        collapseLabel.setOnMouseExited(e -> sidebarCollapseIcon.setIconColor(Color.web(AppTheme.NEUTRAL)));
        collapseToggle.getChildren().add(collapseLabel);
        sideNav.getChildren().add(collapseToggle);

        User currentUser = sessionManager.getCurrentUser();
        boolean isAdmin = currentUser != null && currentUser.hasPermission(User.Permission.CONFIGURE_AWS);

        // ===== MTA Operations Section (Primary Workflow) =====
        mtaOpsSection = new CollapsibleNavSection("MTA Operations", FontAwesomeSolid.ENVELOPE_OPEN_TEXT, AppTheme.CAT_MTA);

        dashboardNav = new NavigationItem("Dashboard", FontAwesomeSolid.TACHOMETER_ALT);
        dashboardNav.setOnAction(e -> { showDashboard(); highlightSection(mtaOpsSection); });

        emailHealthNav = new NavigationItem("Domain Health", FontAwesomeSolid.SHIELD_ALT);
        emailHealthNav.setOnAction(e -> { showEmailHealth(); highlightSection(mtaOpsSection); });

        queueMonitorNav = new NavigationItem("Queue Monitor", FontAwesomeSolid.STREAM);
        queueMonitorNav.setOnAction(e -> { showQueueMonitor(); highlightSection(mtaOpsSection); });

        mtaOpsSection.addNavItem(dashboardNav);
        mtaOpsSection.addNavItem(emailHealthNav);
        mtaOpsSection.addNavItem(queueMonitorNav);

        // ===== PMTA Management Section =====
        pmtaSection = new CollapsibleNavSection("PMTA Management", FontAwesomeSolid.ENVELOPE, AppTheme.CAT_PMTA);

        pmtaStatusNav = new NavigationItem("Service Status", FontAwesomeSolid.HEARTBEAT);
        pmtaStatusNav.setOnAction(e -> { showPmtaStatus(); highlightSection(pmtaSection); });

        pmtaConfigNav = new NavigationItem("Config Manager", FontAwesomeSolid.SLIDERS_H);
        pmtaConfigNav.setOnAction(e -> { showPmtaConfigManager(); highlightSection(pmtaSection); });

        pmtaDkimNav = new NavigationItem("DKIM & Signing", FontAwesomeSolid.KEY);
        pmtaDkimNav.setOnAction(e -> { showPmtaDkim(); highlightSection(pmtaSection); });

        pmtaQueueNav = new NavigationItem("Queue Viewer", FontAwesomeSolid.STREAM);
        pmtaQueueNav.setOnAction(e -> { showPmtaQueueViewer(); highlightSection(pmtaSection); });

        pmtaSection.addNavItem(pmtaStatusNav);
        pmtaSection.addNavItem(pmtaConfigNav);
        pmtaSection.addNavItem(pmtaDkimNav);
        pmtaSection.addNavItem(pmtaQueueNav);

        // ===== AWS Cloud Section =====
        awsSection = new CollapsibleNavSection("AWS Cloud", FontAwesomeSolid.CLOUD, AppTheme.CAT_AWS);

        awsInstancesNav = new NavigationItem("EC2 Instances", FontAwesomeSolid.SERVER);
        awsInstancesNav.setOnAction(e -> { showAwsInstances(); highlightSection(awsSection); });

        awsElasticIpsNav = new NavigationItem("Elastic IPs", FontAwesomeSolid.NETWORK_WIRED);
        awsElasticIpsNav.setOnAction(e -> { showAwsElasticIps(); highlightSection(awsSection); });

        awsSpotInstancesNav = new NavigationItem("Spot Instances", FontAwesomeSolid.BOLT);
        awsSpotInstancesNav.setOnAction(e -> { showAwsSpotInstances(); highlightSection(awsSection); });

        awsSection.addNavItem(awsInstancesNav);
        awsSection.addNavItem(awsElasticIpsNav);
        awsSection.addNavItem(awsSpotInstancesNav);

        // ===== Azure Cloud Section =====
        azureSection = new CollapsibleNavSection("Azure Cloud", FontAwesomeSolid.CLOUD, AppTheme.CAT_AZURE);

        azureVmsNav = new NavigationItem("Virtual Machines", FontAwesomeSolid.SERVER);
        azureVmsNav.setOnAction(e -> { showAzureVms(); highlightSection(azureSection); });

        azurePublicIpsNav = new NavigationItem("Public IPs", FontAwesomeSolid.NETWORK_WIRED);
        azurePublicIpsNav.setOnAction(e -> { showAzurePublicIps(); highlightSection(azureSection); });

        azureSection.addNavItem(azureVmsNav);
        azureSection.addNavItem(azurePublicIpsNav);

        // ===== Manual Servers Section =====
        manualServersSection = new CollapsibleNavSection("Manual Servers", FontAwesomeSolid.HDD, AppTheme.CAT_MANUAL);

        manualServersNav = new NavigationItem("VPS List", FontAwesomeSolid.LIST);
        manualServersNav.setOnAction(e -> { showManualServers(); highlightSection(manualServersSection); });

        manualServersSection.addNavItem(manualServersNav);

        // ===== Operations Section (DNS moved here) =====
        opsSection = new CollapsibleNavSection("Operations", FontAwesomeSolid.COGS, AppTheme.CAT_OPS);

        dnsNav = new NavigationItem("DNS & PTR", FontAwesomeSolid.GLOBE);
        dnsNav.setOnAction(e -> { showDnsManagement(); highlightSection(opsSection); });

        dnsRecordsNav = new NavigationItem("DNS Records", FontAwesomeSolid.DATABASE);
        dnsRecordsNav.setOnAction(e -> { showDnsRecordsManagement(); highlightSection(opsSection); });

        dmarcNav = new NavigationItem("DMARC Manager", FontAwesomeSolid.SHIELD_ALT);
        dmarcNav.setOnAction(e -> { showDmarcManager(); highlightSection(opsSection); });

        serverHealthNav = new NavigationItem("Server Health", FontAwesomeSolid.HEARTBEAT);
        serverHealthNav.setOnAction(e -> { showServerHealthDashboard(); highlightSection(opsSection); });

        realtimeMonitorNav = new NavigationItem("Real-Time Monitor", FontAwesomeSolid.HEARTBEAT);
        realtimeMonitorNav.setOnAction(e -> { showRealtimeMonitoring(); highlightSection(opsSection); });

        sshCredentialsNav = new NavigationItem("SSH Credentials", FontAwesomeSolid.KEY);
        sshCredentialsNav.setOnAction(e -> { showSshCredentialManager(); highlightSection(opsSection); });

        dnsRegistryNav = new NavigationItem("DNS Registry", FontAwesomeSolid.ATLAS);
        dnsRegistryNav.setOnAction(e -> { showDnsRegistry(); highlightSection(opsSection); });

        bulkOpsNav = new NavigationItem("Bulk Operations", FontAwesomeSolid.TASKS);
        bulkOpsNav.setOnAction(e -> { showBulkOperations(); highlightSection(opsSection); });

        automationNav = new NavigationItem("Automation", FontAwesomeSolid.ROBOT);
        automationNav.setOnAction(e -> { showAutomation(); highlightSection(opsSection); });

        auditLogNav = new NavigationItem("Audit Log", FontAwesomeSolid.HISTORY);
        auditLogNav.setOnAction(e -> { showAuditLog(); highlightSection(opsSection); });

        NavigationItem myAccessNav = new NavigationItem("My Access History", FontAwesomeSolid.USER_SHIELD);
        myAccessNav.setOnAction(e -> {
            Window win = sideNav.getScene() != null ? sideNav.getScene().getWindow() : null;
            new com.agency.mtacontrol.ui.components.diagnostics.MyAccessHistoryDialog(win).show();
            highlightSection(opsSection);
        });

        opsSection.addNavItem(dnsNav);
        opsSection.addNavItem(dnsRecordsNav);
        opsSection.addNavItem(dmarcNav);
        opsSection.addNavItem(serverHealthNav);
        opsSection.addNavItem(realtimeMonitorNav);
        opsSection.addNavItem(sshCredentialsNav);
        opsSection.addNavItem(dnsRegistryNav);
        opsSection.addNavItem(bulkOpsNav);
        opsSection.addNavItem(automationNav);
        opsSection.addNavItem(auditLogNav);
        opsSection.addNavItem(myAccessNav);

        sideNav.getChildren().addAll(mtaOpsSection, pmtaSection, awsSection, azureSection, manualServersSection, opsSection);

        // ===== Admin Section - Permission Gated =====
        adminSection = new CollapsibleNavSection("Admin", FontAwesomeSolid.USER_SHIELD, AppTheme.CAT_ADMIN);

        settingsNav = new NavigationItem("Settings", FontAwesomeSolid.COG);
        settingsNav.setOnAction(e -> { showSettings(); highlightSection(adminSection); });

        NavigationItem usersNav = new NavigationItem("User Management", FontAwesomeSolid.USERS);
        usersNav.setOnAction(e -> { showUserManagement(); highlightSection(adminSection); });

        NavigationItem teamActivityNav = new NavigationItem("Team Activity", FontAwesomeSolid.USERS_COG);
        teamActivityNav.setOnAction(e -> { showTeamActivity(); highlightSection(adminSection); });

        adminSection.addNavItem(settingsNav);
        adminSection.addNavItem(usersNav);
        adminSection.addNavItem(teamActivityNav);

        sideNav.getChildren().add(adminSection);

        // ===== Permission-Based Sidebar Visibility =====
        // Whole-section gates (hide the section for anyone without at
        // least one of its member permissions):
        PermissionGuard.bindVisible(adminSection, Permission.SETTINGS_MANAGE, Permission.USERS_MANAGE);
        // PMTA Management is infrastructure configuration — operators
        // should not see it at all. Gated on PMTA_CONFIG which only
        // ADMIN/SUPER_ADMIN carry by default.
        PermissionGuard.bindVisible(pmtaSection, Permission.PMTA_CONFIG);
        // Manual Servers list is view+manage, but neither VIEWER nor
        // OPERATOR has a reason to see it — gating on MANUAL_SERVER_MANAGE
        // hides it from both. If you want operators to SEE but not edit,
        // add a MANUAL_SERVER_VIEW permission later.
        PermissionGuard.bindVisible(manualServersSection, Permission.MANUAL_SERVER_MANAGE);

        // Individual-nav gates (section visible for everyone, but
        // sensitive sub-items hidden):
        PermissionGuard.bindVisible(pmtaConfigNav, Permission.PMTA_CONFIG);
        PermissionGuard.bindVisible(pmtaStatusNav, Permission.PMTA_CONFIG);
        PermissionGuard.bindVisible(pmtaDkimNav, Permission.PMTA_CONFIG);
        PermissionGuard.bindVisible(pmtaQueueNav, Permission.PMTA_CONFIG);
        PermissionGuard.bindVisible(sshCredentialsNav, Permission.SSH_MANAGE);
        // Spot Instances pane uses its own permission so admin can grant
        // Spot Fleet authority to specific operators without unlocking
        // on-demand EC2 launches. ADMIN inherits SPOT_FLEET_MANAGE in
        // Role.java; OPERATOR does not — admin must tick it per-user.
        PermissionGuard.bindVisible(awsSpotInstancesNav, Permission.SPOT_FLEET_MANAGE);
        // Bulk Operations + Automation invoke multiple destructive ops in
        // sequence — gate on OPERATIONS_EXECUTE (which OPERATOR has), but
        // VIEWER / DNS_MANAGER shouldn't see them.
        PermissionGuard.bindVisible(bulkOpsNav, Permission.OPERATIONS_EXECUTE);
        PermissionGuard.bindVisible(automationNav, Permission.OPERATIONS_EXECUTE);

        // Theme toggle at bottom of sidebar
        Region sidebarSpacer = new Region();
        VBox.setVgrow(sidebarSpacer, Priority.ALWAYS);

        HBox themeToggleBox = new HBox(10);
        themeToggleBox.setAlignment(Pos.CENTER_LEFT);
        themeToggleBox.setPadding(new Insets(12, 16, 12, 16));
        themeToggleBox.setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 0 0 0;");

        FontIcon themeIcon = new FontIcon(FontAwesomeSolid.MOON);
        themeIcon.setIconSize(16);
        themeIcon.setIconColor(Color.web(AppTheme.NEUTRAL));

        Label themeLabel = new Label("Dark Mode");
        themeLabel.getStyleClass().add("label-form-field");

        ToggleButton themeToggle = new ToggleButton();
        themeToggle.setSelected(ThemeManager.getInstance().isDarkMode());
        themeToggle.setStyle("-fx-background-color: " + (themeToggle.isSelected() ? AppTheme.PRIMARY : AppTheme.border()) + "; -fx-background-radius: 10; -fx-min-width: 36; -fx-max-width: 36; -fx-min-height: 20; -fx-max-height: 20;");
        themeToggle.setOnAction(e -> {
            ThemeManager.getInstance().toggleDarkMode();
            boolean dark = ThemeManager.getInstance().isDarkMode();
            themeToggle.setSelected(dark);
            themeIcon.setIconCode(dark ? FontAwesomeSolid.SUN : FontAwesomeSolid.MOON);
            themeToggle.setStyle("-fx-background-color: " + (dark ? AppTheme.PRIMARY : AppTheme.border()) + "; -fx-background-radius: 10; -fx-min-width: 36; -fx-max-width: 36; -fx-min-height: 20; -fx-max-height: 20;");
        });

        themeToggleBox.getChildren().addAll(themeIcon, themeLabel, themeToggle);
        sideNav.getChildren().addAll(sidebarSpacer, themeToggleBox);

        return sideNav;
    }

    /**
     * Highlight the active section and deactivate others.
     */
    private void highlightSection(CollapsibleNavSection activeSection) {
        if (mtaOpsSection != null) mtaOpsSection.setActive(activeSection == mtaOpsSection);
        if (pmtaSection != null) pmtaSection.setActive(activeSection == pmtaSection);
        if (awsSection != null) awsSection.setActive(activeSection == awsSection);
        if (azureSection != null) azureSection.setActive(activeSection == azureSection);
        if (manualServersSection != null) manualServersSection.setActive(activeSection == manualServersSection);
        if (opsSection != null) opsSection.setActive(activeSection == opsSection);
        if (adminSection != null) adminSection.setActive(activeSection == adminSection);

        // Auto-expand the active section if collapsed
        if (activeSection != null && !activeSection.isExpanded()) {
            activeSection.setExpanded(true);
        }

        // Paint the breadcrumb section-indicator dot to match the active category color
        if (breadcrumbSectionDot != null && activeSection != null) {
            String color = activeSection.getCategoryColor();
            if (color != null) {
                breadcrumbSectionDot.setStyle("-fx-background-color: " + color + "; -fx-background-radius: 5;");
                breadcrumbSectionDot.setVisible(true);
                breadcrumbSectionDot.setManaged(true);
            }
        }
    }

    private void selectNavItem(NavigationItem item) {
        // MTA Operations nav items
        if (dashboardNav != null) dashboardNav.setSelected(false);
        if (emailHealthNav != null) emailHealthNav.setSelected(false);
        if (queueMonitorNav != null) queueMonitorNav.setSelected(false);

        // PMTA Management nav items
        if (pmtaStatusNav != null) pmtaStatusNav.setSelected(false);
        if (pmtaConfigNav != null) pmtaConfigNav.setSelected(false);
        if (pmtaDkimNav != null) pmtaDkimNav.setSelected(false);
        if (pmtaQueueNav != null) pmtaQueueNav.setSelected(false);

        // AWS nav items
        if (awsInstancesNav != null) awsInstancesNav.setSelected(false);
        if (awsElasticIpsNav != null) awsElasticIpsNav.setSelected(false);

        // Azure nav items
        if (azureVmsNav != null) azureVmsNav.setSelected(false);
        if (azurePublicIpsNav != null) azurePublicIpsNav.setSelected(false);

        // Manual Servers nav items
        if (manualServersNav != null) manualServersNav.setSelected(false);

        // Operations nav items
        if (dnsNav != null) dnsNav.setSelected(false);
        if (dnsRecordsNav != null) dnsRecordsNav.setSelected(false);
        if (dmarcNav != null) dmarcNav.setSelected(false);
        if (serverHealthNav != null) serverHealthNav.setSelected(false);
        if (sshCredentialsNav != null) sshCredentialsNav.setSelected(false);
        if (bulkOpsNav != null) bulkOpsNav.setSelected(false);
        if (automationNav != null) automationNav.setSelected(false);
        if (auditLogNav != null) auditLogNav.setSelected(false);

        // Admin nav items
        if (settingsNav != null) settingsNav.setSelected(false);

        item.setSelected(true);
    }

    /**
     * Toggle sidebar between expanded and collapsed states with smooth animation.
     */
    private void toggleSidebar(FontIcon toggleIcon) {
        sidebarCollapsed = !sidebarCollapsed;

        double targetWidth = sidebarCollapsed ? 52 : 240;

        toggleIcon.setIconCode(sidebarCollapsed
                ? FontAwesomeSolid.ANGLE_DOUBLE_RIGHT
                : FontAwesomeSolid.ANGLE_DOUBLE_LEFT);

        // When collapsing, switch nav items to icon-only mode immediately (before animation)
        if (sidebarCollapsed) {
            updateNavCollapsedMode(true);
        }

        // Animate sidebar width
        Timeline sidebarAnim = new Timeline();
        if (sideNavScroll != null) {
            sidebarAnim.getKeyFrames().add(new KeyFrame(
                    Duration.millis(AppTheme.ANIM_NORMAL),
                    new KeyValue(sideNav.prefWidthProperty(), targetWidth, Interpolator.EASE_BOTH),
                    new KeyValue(sideNav.minWidthProperty(), targetWidth, Interpolator.EASE_BOTH),
                    new KeyValue(sideNav.maxWidthProperty(), targetWidth, Interpolator.EASE_BOTH),
                    new KeyValue(sideNavScroll.minWidthProperty(), targetWidth, Interpolator.EASE_BOTH),
                    new KeyValue(sideNavScroll.maxWidthProperty(), targetWidth, Interpolator.EASE_BOTH)
            ));
        } else {
            sidebarAnim.getKeyFrames().add(new KeyFrame(
                    Duration.millis(AppTheme.ANIM_NORMAL),
                    new KeyValue(sideNav.prefWidthProperty(), targetWidth, Interpolator.EASE_BOTH),
                    new KeyValue(sideNav.minWidthProperty(), targetWidth, Interpolator.EASE_BOTH),
                    new KeyValue(sideNav.maxWidthProperty(), targetWidth, Interpolator.EASE_BOTH)
            ));
        }

        // When expanding, switch nav items to full mode after animation completes
        if (!sidebarCollapsed) {
            sidebarAnim.setOnFinished(e -> updateNavCollapsedMode(false));
        }

        sidebarAnim.play();
    }

    private void updateNavCollapsedMode(boolean collapsed) {
        CollapsibleNavSection[] sections = {mtaOpsSection, pmtaSection, awsSection, azureSection, manualServersSection, opsSection, adminSection};
        for (CollapsibleNavSection section : sections) {
            if (section != null) section.setCollapsedMode(collapsed);
        }

        NavigationItem[] navItems = {dashboardNav, emailHealthNav, queueMonitorNav,
            pmtaStatusNav, pmtaConfigNav, pmtaDkimNav, pmtaQueueNav,
            awsInstancesNav, awsElasticIpsNav, azureVmsNav, azurePublicIpsNav, manualServersNav,
            dnsNav, dnsRecordsNav, dmarcNav, serverHealthNav, sshCredentialsNav, dnsRegistryNav,
            bulkOpsNav, automationNav, auditLogNav, settingsNav};
        for (NavigationItem item : navItems) {
            if (item != null) item.setCollapsedMode(collapsed);
        }
    }

    /**
     * Register a factory for the currently displayed view so the universal
     * Detach button in the breadcrumb can pop it into a new window. Each
     * show*() method should call this right after setContent() with a stable
     * id (used for de-duplication) and a fresh-build factory.
     */
    private void enableDetach(String id, String title, java.util.function.Supplier<javafx.scene.Parent> factory) {
        this.currentDetachId = id;
        this.currentDetachTitle = title;
        this.currentDetachFactory = factory;
        if (breadcrumbDetachBtn != null) {
            boolean show = id != null && factory != null;
            breadcrumbDetachBtn.setVisible(show);
            breadcrumbDetachBtn.setManaged(show);
        }
    }

    /** Hide the Detach button (for views that don't make sense detached). */
    private void disableDetach() {
        enableDetach(null, null, null);
    }

    private void setContent(Pane content) {
        // Reset detach registration on each navigation — show*() methods opt in
        // by calling enableDetach(...) immediately after setContent(...).
        disableDetach();

        // Check if there is existing content (ignoring toast overlay)
        Node existingContent = contentArea.getChildren().stream()
                .filter(node -> !node.getStyleClass().contains("toast-stack"))
                .findFirst().orElse(null);

        // If content area has no real content, just add and animate in
        if (existingContent == null) {
            content.setOpacity(0);
            content.setTranslateY(12);
            contentArea.getChildren().add(0, content);

            FadeTransition fadeIn = new FadeTransition(Duration.millis(AppTheme.ANIM_NORMAL), content);
            fadeIn.setFromValue(0);
            fadeIn.setToValue(1);

            TranslateTransition slideUp = new TranslateTransition(Duration.millis(AppTheme.ANIM_NORMAL), content);
            slideUp.setFromY(12);
            slideUp.setToY(0);
            slideUp.setInterpolator(Interpolator.EASE_OUT);

            new ParallelTransition(fadeIn, slideUp).play();
            return;
        }

        // Fade out old content, then swap and fade in new
        FadeTransition fadeOut = new FadeTransition(Duration.millis(100), existingContent);
        fadeOut.setFromValue(1.0);
        fadeOut.setToValue(0.0);
        fadeOut.setOnFinished(e -> {
            // Remove all children except toast overlay, then add new content
            contentArea.getChildren().removeIf(node -> !node.getStyleClass().contains("toast-stack"));
            contentArea.getChildren().add(0, content);
            content.setOpacity(0);
            content.setTranslateY(12);

            FadeTransition fadeIn = new FadeTransition(Duration.millis(150), content);
            fadeIn.setFromValue(0.0);
            fadeIn.setToValue(1.0);

            TranslateTransition slideUp = new TranslateTransition(Duration.millis(150), content);
            slideUp.setFromY(12);
            slideUp.setToY(0);
            slideUp.setInterpolator(Interpolator.EASE_OUT);

            new ParallelTransition(fadeIn, slideUp).play();
        });
        fadeOut.play();
    }

    /**
     * Show skeleton loading placeholder, then build actual content.
     * Uses a brief pause so the skeleton renders before the view is built on the FX thread.
     */
    private void setContentWithSkeleton(SkeletonType type, java.util.function.Supplier<Pane> contentBuilder) {
        // Reset detach registration on each navigation — show*() methods opt in
        // by calling enableDetach(...) after they finish building the view.
        disableDetach();
        VBox skeleton = switch (type) {
            case TABLE -> SkeletonLoader.tableSkeleton(8, 5);
            case DASHBOARD -> {
                VBox dash = new VBox(16);
                dash.setPadding(new Insets(24));
                dash.getChildren().addAll(
                    SkeletonLoader.dashboardSkeleton(4),
                    SkeletonLoader.tableSkeleton(5, 4)
                );
                yield dash;
            }
        };
        skeleton.setPadding(new Insets(24));

        // Remove all children except toast overlay
        contentArea.getChildren().removeIf(node -> !node.getStyleClass().contains("toast-stack"));
        contentArea.getChildren().add(0, skeleton);

        // Brief pause to let skeleton render, then build actual content on FX thread
        PauseTransition delay = new PauseTransition(Duration.millis(150));
        delay.setOnFinished(e -> {
            Pane actual = contentBuilder.get();
            actual.setOpacity(0);
            actual.setTranslateY(12);
            // Remove all children except toast overlay
            contentArea.getChildren().removeIf(node -> !node.getStyleClass().contains("toast-stack"));
            contentArea.getChildren().add(0, actual);

            FadeTransition fadeIn = new FadeTransition(Duration.millis(AppTheme.ANIM_NORMAL), actual);
            fadeIn.setFromValue(0);
            fadeIn.setToValue(1);

            TranslateTransition slideUp = new TranslateTransition(Duration.millis(AppTheme.ANIM_NORMAL), actual);
            slideUp.setFromY(12);
            slideUp.setToY(0);
            slideUp.setInterpolator(Interpolator.EASE_OUT);

            new ParallelTransition(fadeIn, slideUp).play();
        });
        delay.play();
    }

    private enum SkeletonType { TABLE, DASHBOARD }

    // ===== Account Context =====

    private void onAccountSwitched(CloudAccount oldAccount, CloudAccount newAccount) {
        // Drop the cached AWS client factories — they hold references to the
        // old account's session credentials and HTTP connection pools.
        invalidateAwsClientFactoryCache();

        // Remember this user's choice in their own workspace so the next login
        // reopens on the same account. Was previously implicit via the shared
        // CloudAccount.isDefault flag, which leaked the choice across users.
        persistPreferredCloudAccount(newAccount);

        // Save current account's data to per-account cache
        if (oldAccount != null && !cachedServers.isEmpty()) {
            perAccountServers.put(oldAccount.getId(), new java.util.ArrayList<>(cachedServers));
            if (perAccountServers.size() > 5) {
                String oldestKey = perAccountServers.keySet().iterator().next();
                if (!oldestKey.equals(oldAccount.getId())) {
                    perAccountServers.remove(oldestKey);
                }
            }
        }
        if (oldAccount != null && !cachedElasticIps.isEmpty()) {
            perAccountElasticIps.put(oldAccount.getId(), new java.util.ArrayList<>(cachedElasticIps));
            if (perAccountElasticIps.size() > 5) {
                String oldestKey = perAccountElasticIps.keySet().iterator().next();
                if (!oldestKey.equals(oldAccount.getId())) {
                    perAccountElasticIps.remove(oldestKey);
                }
            }
        }

        // Restore new account's data from cache (instant switch)
        if (newAccount != null && perAccountServers.containsKey(newAccount.getId())) {
            cachedServers.setAll(perAccountServers.get(newAccount.getId()));
        } else {
            cachedServers.clear();
        }
        // Refresh dashboard heatmap with new account's servers
        refreshDashboardHeatmap();
        if (newAccount != null && perAccountElasticIps.containsKey(newAccount.getId())) {
            cachedElasticIps.setAll(perAccountElasticIps.get(newAccount.getId()));
        } else {
            cachedElasticIps.clear();
        }

        // Invalidate cached views so they rebuild with the new account's data
        cachedAwsInstancesView = null;
        cachedAwsElasticIpsView = null;
        cachedPmtaStatusPane = null;
        cachedPmtaDkimPane = null;
        cachedPmtaQueuePane = null;
        cachedPmtaConfigPane = null;
        cachedDnsRecordsPane = null;
        cachedDomainHealthDashboard = null;
        cachedAuditTrailPane = null;

        // Update the account context bar
        updateAccountContextBar();

        // Show which account is now active (suppress on initial load)
        if (oldAccount != null && newAccount != null) {
            ToastNotification.info("Switched to: " + newAccount.getDisplayName());
        }

        // Navigate to dashboard — views will use restored cached data or trigger fresh discovery
        if (contentArea != null && contentArea.getScene() != null) {
            showDashboard();
        }
    }

    private void buildAccountContextBar() {
        accountContextBar = new HBox(12);
        accountContextBar.setAlignment(Pos.CENTER_LEFT);
        accountContextBar.setPadding(new Insets(6, 16, 6, 16));
        accountContextBar.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "10; -fx-border-color: " + AppTheme.PRIMARY + "30; -fx-border-width: 0 0 1 0;");
        accountContextBar.setVisible(false);
        accountContextBar.setManaged(false);

        FontIcon lockIcon = new FontIcon(FontAwesomeSolid.LOCK);
        lockIcon.setIconSize(12);
        lockIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label contextLabel = new Label();
        contextLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.PRIMARY + "; -fx-font-weight: 500;");

        accountContextBar.getChildren().addAll(lockIcon, contextLabel);
    }

    private void updateAccountContextBar() {
        if (accountContextBar == null) return;
        CloudAccount active = cloudAccountRegistry.getActiveAccount();
        if (active != null) {
            AWSSessionManager sm = cloudAccountRegistry.getSessionManager(active);
            boolean hasSession = sm != null && sm.hasActiveSession();

            String text = active.getDisplayName() + " (" + active.getRegion().id() + ")";
            if (hasSession) {
                text += " \u2022 Session Active";
                if (sm.getActiveRoleName() != null) {
                    text += " as " + sm.getActiveRoleName();
                }
            } else {
                text += " \u2022 Disconnected";
            }

            // Update the label in the bar
            if (accountContextBar.getChildren().size() > 1) {
                ((Label) accountContextBar.getChildren().get(1)).setText(text);
            }
            accountContextBar.setVisible(true);
            accountContextBar.setManaged(true);
        } else {
            accountContextBar.setVisible(false);
            accountContextBar.setManaged(false);
        }
    }

    // ===== View Methods =====

    private void showDashboard() {
        selectNavItem(dashboardNav);
        breadcrumbNav.setPath("MTA Operations", "Dashboard");
        setContentWithSkeleton(SkeletonType.DASHBOARD, this::buildDashboardView);
        enableDetach("dashboard", "Dashboard", this::buildDashboardView);
    }

    private void showPmtaStatus() {
        selectNavItem(pmtaStatusNav);
        breadcrumbNav.setPath("PMTA Management", "Service Status");
        if (cachedPmtaStatusPane == null) {
            cachedPmtaStatusPane = new PmtaServiceStatusPane(vaultService, getAllCombinedServers());
        }
        setContent(cachedPmtaStatusPane);
        enableDetach("pmta-status", "PMTA Service Status",
                () -> new PmtaServiceStatusPane(vaultService, getAllCombinedServers()));
    }

    private void showPmtaConfigManager() {
        selectNavItem(pmtaConfigNav);
        breadcrumbNav.setPath("PMTA Management", "Config Manager");
        if (cachedPmtaConfigPane == null) {
            cachedPmtaConfigPane = new PmtaConfigManagerPane(vaultService, getAllCombinedServers());
        }
        setContent(cachedPmtaConfigPane);
        enableDetach("pmta-config", "PMTA Config Manager",
                () -> new PmtaConfigManagerPane(vaultService, getAllCombinedServers()));
    }

    private void showPmtaDkim() {
        selectNavItem(pmtaDkimNav);
        breadcrumbNav.setPath("PMTA Management", "DKIM & Signing");
        if (cachedPmtaDkimPane == null) {
            cachedPmtaDkimPane = new PmtaDkimPane(vaultService, getAllCombinedServers());
            // Wire a live supplier so the in-dialog server picker always sees
            // the latest discovery results — not the snapshot frozen at pane
            // construction. Fixes "0 servers" when DKIM is opened before
            // discovery completes.
            cachedPmtaDkimPane.setServerSupplier(this::getAllCombinedServers);
        } else {
            // Refresh server list in case discovery completed since last view
            cachedPmtaDkimPane.refreshServers(getAllCombinedServers());
        }
        setContent(cachedPmtaDkimPane);
        enableDetach("pmta-dkim", "DKIM & Signing",
                () -> {
                    PmtaDkimPane p = new PmtaDkimPane(vaultService, getAllCombinedServers());
                    p.setServerSupplier(this::getAllCombinedServers);
                    return p;
                });
    }

    private void showPmtaQueueViewer() {
        selectNavItem(pmtaQueueNav);
        breadcrumbNav.setPath("PMTA Management", "Queue Viewer");
        if (cachedPmtaQueuePane == null) {
            cachedPmtaQueuePane = new PmtaQueueViewerPane(vaultService, getAllCombinedServers());
        }
        setContent(cachedPmtaQueuePane);
        enableDetach("pmta-queue", "PMTA Queue Viewer",
                () -> new PmtaQueueViewerPane(vaultService, getAllCombinedServers()));
    }

    private DomainHealthDashboard cachedDomainHealthDashboard;

    private void showEmailHealth() {
        selectNavItem(emailHealthNav);
        breadcrumbNav.setPath("MTA Operations", "Domain Health");
        if (cachedDomainHealthDashboard == null) {
            cachedDomainHealthDashboard = new DomainHealthDashboard();
        }
        setContent(cachedDomainHealthDashboard);
        enableDetach("domain-health", "Domain Health", DomainHealthDashboard::new);
    }

    private void showQueueMonitor() {
        selectNavItem(queueMonitorNav);
        breadcrumbNav.setPath("MTA Operations", "Queue Monitor");
        setContent(buildQueueMonitorView());
        enableDetach("queue-monitor", "Queue Monitor", this::buildQueueMonitorView);
    }

    private void showAuditLog() {
        selectNavItem(auditLogNav);
        breadcrumbNav.setPath("Operations", "Audit Log");
        setContent(buildAuditLogView());
        enableDetach("audit-log", "Activity Log", this::buildAuditLogView);
    }

    // ===== AWS View Methods =====

    private void showAwsInstances() {
        if (!cloudAccountRegistry.canCurrentUserAccessActiveAccount()) {
            ToastNotification.warning("No accessible account selected. Select a permitted account first.");
            return;
        }
        selectNavItem(awsInstancesNav);
        breadcrumbNav.setPath("AWS Cloud", "EC2 Instances");
        if (cachedAwsInstancesView == null) {
            setContentWithSkeleton(SkeletonType.TABLE, () -> {
                cachedAwsInstancesView = buildAwsInstancesView();
                return cachedAwsInstancesView;
            });
        } else {
            setContent(cachedAwsInstancesView);
        }
        enableDetach("aws-ec2", "EC2 Instances", this::buildAwsInstancesView);
    }

    private void showAwsElasticIps() {
        if (!cloudAccountRegistry.canCurrentUserAccessActiveAccount()) {
            ToastNotification.warning("No accessible account selected. Select a permitted account first.");
            return;
        }
        selectNavItem(awsElasticIpsNav);
        breadcrumbNav.setPath("AWS Cloud", "Elastic IPs");
        if (cachedAwsElasticIpsView == null) {
            setContentWithSkeleton(SkeletonType.TABLE, () -> {
                cachedAwsElasticIpsView = buildAwsElasticIpsView();
                return cachedAwsElasticIpsView;
            });
        } else {
            setContent(cachedAwsElasticIpsView);
        }
        enableDetach("aws-eip", "Elastic IPs", this::buildAwsElasticIpsView);
    }

    private void showAwsSpotInstances() {
        // Admin-only check
        User currentUser = sessionManager.getCurrentUser();
        if (currentUser == null || currentUser.getRole() != User.Role.ADMIN) {
            ToastNotification.warning("Spot Instance management requires admin access");
            return;
        }
        selectNavItem(awsSpotInstancesNav);
        breadcrumbNav.setPath("AWS Cloud", "Spot Instances");
        setContentWithSkeleton(SkeletonType.TABLE, this::buildAwsSpotInstancesView);
        enableDetach("aws-spot", "Spot Instances", this::buildAwsSpotInstancesView);
    }

    // ===== Azure View Methods =====

    private void showAzureVms() {
        selectNavItem(azureVmsNav);
        breadcrumbNav.setPath("Azure Cloud", "Virtual Machines");
        setContentWithSkeleton(SkeletonType.TABLE, this::buildAzureVmsView);
        enableDetach("azure-vms", "Azure Virtual Machines", this::buildAzureVmsView);
    }

    private void showAzurePublicIps() {
        selectNavItem(azurePublicIpsNav);
        breadcrumbNav.setPath("Azure Cloud", "Public IPs");
        setContentWithSkeleton(SkeletonType.TABLE, this::buildAzurePublicIpsView);
        enableDetach("azure-ips", "Azure Public IPs", this::buildAzurePublicIpsView);
    }

    // ===== Manual Servers View Methods =====

    private void showManualServers() {
        selectNavItem(manualServersNav);
        breadcrumbNav.setPath("Manual Servers", "VPS List");
        setContentWithSkeleton(SkeletonType.TABLE, this::buildManualServersView);
        enableDetach("manual-servers", "Manual Servers", this::buildManualServersView);
    }

    // ===== Operations View Methods =====

    private void showDnsManagement() {
        selectNavItem(dnsNav);
        breadcrumbNav.setPath("Operations", "DNS & PTR");
        setContent(buildDnsView());
        enableDetach("dns-mgmt", "DNS & PTR", this::buildDnsView);
    }

    private void showDnsRecordsManagement() {
        selectNavItem(dnsRecordsNav);
        breadcrumbNav.setPath("Operations", "DNS Records");
        if (cachedDnsRecordsPane == null) {
            cachedDnsRecordsPane = new DnsRecordsManagerPane(vaultService);
        }
        setContent(cachedDnsRecordsPane);
        enableDetach("dns-records", "DNS Records",
                () -> new DnsRecordsManagerPane(vaultService));
    }

    private void showDmarcManager() {
        selectNavItem(dmarcNav);
        breadcrumbNav.setPath("Operations", "DMARC Manager");

        // Embed DMARC manager as a pane instead of a floating dialog
        VBox dmarcPane = new VBox(20);
        dmarcPane.setPadding(new Insets(24));
        dmarcPane.getStyleClass().add("bg-primary");

        // Header
        HBox header = new HBox(12);
        header.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        FontIcon dmarcIcon = new FontIcon(FontAwesomeSolid.CHECK_DOUBLE);
        dmarcIcon.setIconSize(24);
        dmarcIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        VBox titleBox = new VBox(4);
        Label title = new Label("DMARC Record Management");
        title.getStyleClass().add("label-page-header");
        Label subtitle = new Label("Build and apply DMARC policies to protect your domains from email spoofing");
        subtitle.getStyleClass().add("label-form-field");
        titleBox.getChildren().addAll(title, subtitle);
        header.getChildren().addAll(dmarcIcon, titleBox);

        // Open dialog button
        Button openDialogBtn = new Button("Open DMARC Builder");
        AppTheme.styleButton(openDialogBtn, AppTheme.ButtonType.PRIMARY);
        openDialogBtn.setOnAction(e -> {
            // DMARC records are team-shared — lock so two admins editing
            // policies at once don't race on the vault.
            Window owner = openDialogBtn.getScene() != null ? openDialogBtn.getScene().getWindow() : null;
            com.agency.mtacontrol.service.sync.ResourceLockService.Lease lease = null;
            if (com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) {
                lease = com.agency.mtacontrol.ui.components.diagnostics.LockedEditGuard
                        .acquireOrPrompt(owner, "dmarc-builder", 300, "DMARC Builder");
                if (lease == null) return;
            }
            try {
                new DmarcManagerDialog(vaultService).showAndWait();
            } finally {
                if (lease != null) lease.release();
            }
        });

        // Info card
        VBox infoCard = new VBox(12);
        infoCard.getStyleClass().add("card-elevated");
        infoCard.setPadding(new Insets(20));
        Label infoTitle = new Label("About DMARC");
        infoTitle.getStyleClass().add("label-section-header");
        Label infoText = new Label(
            "DMARC (Domain-based Message Authentication, Reporting & Conformance) " +
            "tells receiving email servers what to do when SPF and DKIM checks fail.\n\n" +
            "Policies:\n" +
            "  none — Monitor only (reports but no action)\n" +
            "  quarantine — Send suspicious emails to spam\n" +
            "  reject — Block suspicious emails entirely");
        infoText.getStyleClass().add("label-form-field");
        infoText.setWrapText(true);
        infoCard.getChildren().addAll(infoTitle, infoText);

        dmarcPane.getChildren().addAll(header, openDialogBtn, infoCard);

        ScrollPane scroll = new ScrollPane(dmarcPane);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("scroll-transparent");
        StackPane wrapper = new StackPane(scroll);
        setContent(wrapper);
        // No detach for DMARC manager — it's just an entry point to a modal dialog.
    }

    private void showServerHealthDashboard() {
        selectNavItem(serverHealthNav);
        breadcrumbNav.setPath("Operations", "Server Health");
        setContent(new com.agency.mtacontrol.ui.components.ServerHealthDashboard(vaultService, new ArrayList<>(cachedServers)));
        enableDetach("server-health", "Server Health",
                () -> new com.agency.mtacontrol.ui.components.ServerHealthDashboard(vaultService, new ArrayList<>(cachedServers)));
    }

    private void showRealtimeMonitoring() {
        selectNavItem(realtimeMonitorNav);
        breadcrumbNav.setPath("Operations", "Real-Time Monitor");
        com.agency.mtacontrol.ui.components.RealtimeMonitoringPane pane =
                new com.agency.mtacontrol.ui.components.RealtimeMonitoringPane(() -> cachedServers);
        setContent(pane);
        pane.start();
        enableDetach("rt-monitor", "Real-Time Monitoring",
                () -> {
                    com.agency.mtacontrol.ui.components.RealtimeMonitoringPane p =
                            new com.agency.mtacontrol.ui.components.RealtimeMonitoringPane(() -> cachedServers);
                    p.start();
                    return p;
                });
    }

    private com.agency.mtacontrol.ui.components.ServerDnsRegistryPane dnsRegistryPane;

    private void showDnsRegistry() {
        selectNavItem(dnsRegistryNav);
        breadcrumbNav.setPath("Operations", "DNS Registry");

        if (dnsRegistryPane == null) {
            dnsRegistryPane = new com.agency.mtacontrol.ui.components.ServerDnsRegistryPane(
                    vaultService, cachedElasticIps, getAllCombinedServers());
        } else {
            dnsRegistryPane.refresh();
        }

        setContent(new StackPane(dnsRegistryPane));
        enableDetach("dns-registry", "DNS Registry",
                () -> new com.agency.mtacontrol.ui.components.ServerDnsRegistryPane(
                        vaultService, cachedElasticIps, getAllCombinedServers()));
    }

    private void showPersonalVault() {
        try {
            com.agency.mtacontrol.ui.components.PersonalVaultDialog dlg =
                    new com.agency.mtacontrol.ui.components.PersonalVaultDialog(vaultService);
            dlg.showAndWait();
        } catch (Exception e) {
            log.error("Failed to open Personal Vault", e);
            com.agency.mtacontrol.ui.components.ToastNotification.error(
                    "Failed to open Personal Vault: " + e.getMessage(), 5000);
        }
    }

    private void showSshCredentialManager() {
        selectNavItem(sshCredentialsNav);
        breadcrumbNav.setPath("Operations", "SSH Credentials");

        VBox sshPane = new VBox(16);
        sshPane.setPadding(new Insets(24));
        sshPane.getStyleClass().add("bg-primary");

        // Header
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        FontIcon sshIcon = new FontIcon(FontAwesomeSolid.KEY);
        sshIcon.setIconSize(24);
        sshIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        VBox titleBox = new VBox(4);
        Label title = new Label("SSH Credential Manager");
        title.getStyleClass().add("label-display-sm");
        Label subtitle = new Label("Manage SSH access for all your servers");
        subtitle.getStyleClass().add("label-form-field");
        titleBox.getChildren().addAll(title, subtitle);
        header.getChildren().addAll(sshIcon, titleBox);

        // Summary cards
        List<Server> allSvrs = getAllCombinedServers();
        com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();

        long perServerCount = 0, customProfileCount = 0, providerProfileCount = 0, providerDefaultCount = 0,
             globalProfileCount = 0, globalDefaultCount = 0, noCredsCount = 0;
        for (Server s : allSvrs) {
            var resolved = com.agency.mtacontrol.service.ssh.SshCredentialResolver.resolve(vault, s);
            if (resolved == null || resolved.getCredentials() == null) noCredsCount++;
            else {
                String src = resolved.getSource() != null ? resolved.getSource().name() : "";
                switch (src) {
                    case "SERVER_ID", "HOST_IP", "LABEL_MAP" -> perServerCount++;
                    case "PROFILE" -> customProfileCount++;
                    case "PROVIDER_PROFILE" -> providerProfileCount++;
                    case "PROVIDER_DEFAULT" -> providerDefaultCount++;
                    case "GLOBAL_PROFILE" -> globalProfileCount++;
                    case "GLOBAL_DEFAULT" -> globalDefaultCount++;
                    default -> noCredsCount++;
                }
            }
        }

        // Consolidated stats — the old breakdown had 8 cards across 7 obscure
        // categories users don't understand. Now we show 4 outcome-oriented
        // metrics that map to the questions operators actually ask:
        //   • Total servers — what's the inventory size?
        //   • Configured — how many have any credential resolved?
        //   • Missing — how many need attention?
        //   • Profiles — how many reusable profiles are defined?
        // The detailed breakdown is still available in the Source column of
        // the All Servers tab, where it's contextual.
        long configuredCount = allSvrs.size() - noCredsCount;
        int totalProfiles = 0;
        if (vault != null) {
            totalProfiles = vault.getGlobalProfiles().size()
                    + vault.getCustomProfiles().size();
            for (com.agency.mtacontrol.model.CloudProvider p :
                    com.agency.mtacontrol.model.CloudProvider.values()) {
                totalProfiles += vault.getProviderProfiles(p).size();
            }
        }

        FlowPane statsRow = new FlowPane(12, 12);
        statsRow.getChildren().addAll(
            createSshStatCard("Total Servers", String.valueOf(allSvrs.size()), AppTheme.PRIMARY),
            createSshStatCard("Configured", String.valueOf(configuredCount),
                    configuredCount == allSvrs.size() ? AppTheme.SUCCESS : AppTheme.WARNING),
            createSshStatCard("Missing Credentials", String.valueOf(noCredsCount),
                    noCredsCount > 0 ? AppTheme.DANGER : AppTheme.SUCCESS),
            createSshStatCard("SSH Profiles", String.valueOf(totalProfiles), AppTheme.INFO)
        );

        // Primary action toolbar — search + Test-All + Add-Profile in one
        // strip. Replaces the buried "+ Add Profile" buttons inside each
        // profile section and the disconnected action-button row under the
        // table, giving the page one obvious place to take action.
        TextField sshSearchField = new TextField();
        sshSearchField.setPromptText("Search servers, IPs, usernames…");
        sshSearchField.getStyleClass().add("styled-input");
        sshSearchField.setPrefWidth(300);

        Button addProfileBtn = new Button("+ New SSH Profile");
        addProfileBtn.getStyleClass().addAll("button", "button-primary");
        FontIcon addIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addIcon.setIconSize(11);
        addIcon.setIconColor(Color.WHITE);
        addProfileBtn.setGraphic(addIcon);
        addProfileBtn.setOnAction(e -> {
            if (vault == null) { ToastNotification.error("No vault available"); return; }
            // Open a real creation dialog so the user picks scope, name, and
            // credentials up front — instead of dumping a placeholder profile
            // into the list that they have to find and fill in manually.
            openNewSshProfileDialog(vault, sshPane);
        });

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().addAll("button", "button-ghost");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(11);
        refreshBtn.setGraphic(refreshIcon);
        refreshBtn.setOnAction(e -> showSshCredentialManager());

        Region toolbarSpacer = new Region();
        HBox.setHgrow(toolbarSpacer, Priority.ALWAYS);

        HBox actionBar = new HBox(8, sshSearchField, toolbarSpacer, refreshBtn, addProfileBtn);
        actionBar.setAlignment(Pos.CENTER_LEFT);
        actionBar.setPadding(new Insets(4, 0, 4, 0));

        // ===== TabPane with 3 tabs =====
        TabPane tabPane = new TabPane();
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabPane.getStyleClass().add("scroll-transparent");
        VBox.setVgrow(tabPane, Priority.ALWAYS);

        // --- TAB 1: All Servers ---
        Tab allServersTab = new Tab("All Servers");
        allServersTab.setGraphic(createTabIcon(FontAwesomeSolid.SERVER));
        VBox allServersContent = new VBox(12);
        allServersContent.setPadding(new Insets(16));
        allServersContent.getStyleClass().add("bg-primary");

        // Server table
        TableView<SshServerRow> serverTable = new TableView<>();
        this.sshTable = serverTable;
        serverTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        serverTable.setPrefHeight(300);
        serverTable.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);
        VBox.setVgrow(serverTable, Priority.ALWAYS);

        TableColumn<SshServerRow, String> nameCol = new TableColumn<>("Server");
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name));
        nameCol.setPrefWidth(120);

        TableColumn<SshServerRow, String> ipCol = new TableColumn<>("IP Address");
        ipCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().ip));

        TableColumn<SshServerRow, String> provCol = new TableColumn<>("Provider");
        provCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().provider));
        provCol.setPrefWidth(80);

        TableColumn<SshServerRow, String> userCol = new TableColumn<>("Username");
        userCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().username));

        TableColumn<SshServerRow, String> authCol = new TableColumn<>("Auth");
        authCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().authType));
        authCol.setPrefWidth(80);

        TableColumn<SshServerRow, String> sourceCol = new TableColumn<>("Source");
        sourceCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().source));
        sourceCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setGraphic(null); setStyle(""); return; }
                // Render the source as a pill chip — same visual language as
                // other category badges in the app (provider chips, role
                // chips, etc.) instead of raw coloured text.
                String color = switch (item) {
                    case "Per-Server", "Host Match", "Label Match" -> AppTheme.SUCCESS;
                    case "Custom Profile" -> "#8B5CF6";
                    case "Provider Profile" -> AppTheme.ACCENT;
                    case "Provider" -> "#D97706";
                    case "Global Profile" -> AppTheme.INFO;
                    case "Global" -> "#6B7280";
                    default -> AppTheme.DANGER;
                };
                Label chip = new Label(item);
                chip.setStyle("-fx-background-color: " + color + "22; "
                        + "-fx-text-fill: " + color + "; "
                        + "-fx-font-size: 10px; -fx-font-weight: 700; "
                        + "-fx-padding: 3 10 3 10; "
                        + "-fx-background-radius: 10;");
                setGraphic(chip);
                setText(null);
            }
        });

        TableColumn<SshServerRow, String> profileCol = new TableColumn<>("Profile");
        profileCol.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().profileName));
        profileCol.setPrefWidth(100);
        profileCol.setCellFactory(col -> new javafx.scene.control.TableCell<SshServerRow, String>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.isEmpty()) { setText("\u2014"); getStyleClass().add("text-tertiary"); return; }
                setText(item);
                setStyle("-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-font-weight: 600; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");
            }
        });

        TableColumn<SshServerRow, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status));
        statusCol.setPrefWidth(80);
        statusCol.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setGraphic(null); setStyle(""); return; }

                javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(4);
                String color;
                switch (item) {
                    case "OK" -> { color = AppTheme.SUCCESS; dot.setFill(javafx.scene.paint.Color.web(color)); }
                    case "Failed" -> { color = AppTheme.DANGER; dot.setFill(javafx.scene.paint.Color.web(color)); }
                    case "None" -> { color = AppTheme.DANGER; dot.setFill(javafx.scene.paint.Color.web(color)); }
                    default -> { color = AppTheme.NEUTRAL; dot.setFill(javafx.scene.paint.Color.web(color)); } // "Configured", "Untested"
                }

                HBox box = new HBox(4, dot, new Label(item));
                box.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                ((Label) box.getChildren().get(1)).setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-font-weight: 600; -fx-text-fill: " + color + ";");
                setGraphic(box);
                setText(null);
            }
        });

        serverTable.getColumns().addAll(nameCol, ipCol, provCol, userCol, authCol, sourceCol, profileCol, statusCol);

        // Right-click context menu
        ContextMenu serverContextMenu = new ContextMenu();

        MenuItem testItem = new MenuItem("Test Connection");
        testItem.setOnAction(ev -> {
            SshServerRow sel = serverTable.getSelectionModel().getSelectedItem();
            if (sel != null && sel.server != null) {
                testSingleServer(sel, serverTable);
            }
        });

        MenuItem copyIpItem = new MenuItem("Copy IP Address");
        copyIpItem.setOnAction(ev -> {
            SshServerRow sel = serverTable.getSelectionModel().getSelectedItem();
            if (sel != null && sel.ip != null) {
                javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
                cc.putString(sel.ip);
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
                ToastNotification.success("IP copied: " + sel.ip);
            }
        });

        MenuItem removeOverrideItem = new MenuItem("Remove Override");
        removeOverrideItem.setOnAction(ev -> {
            SshServerRow sel = serverTable.getSelectionModel().getSelectedItem();
            if (sel != null && sel.server != null) {
                String sId = sel.server.getId();
                if (sId != null) {
                    vault.removeCredentialsIf(c -> c instanceof Credentials.SshCredentials ssh && sId.equals(ssh.getServerId()));
                }
                vault.removeProfileAssignment(sId);
                vault.removeProfileAssignment(sel.name);
                vaultService.saveCurrentVaultAsync();
                ToastNotification.success("Override removed for " + sel.name);
                showSshCredentialManager();
            }
        });

        serverContextMenu.getItems().addAll(testItem, copyIpItem, new SeparatorMenuItem(), removeOverrideItem);
        serverTable.setContextMenu(serverContextMenu);

        // Populate table
        ObservableList<SshServerRow> sshRows = FXCollections.observableArrayList();
        for (int i = 0; i < allSvrs.size(); i++) {
            Server s = allSvrs.get(i);
            SshServerRow row = new SshServerRow();
            row.server = s;
            row.name = s.getDisplayName();
            row.ip = s.getPrimaryPublicIp() != null ? s.getPrimaryPublicIp() : "";
            row.provider = s.getProvider() != null ? s.getProvider().name() : "";

            var resolved = com.agency.mtacontrol.service.ssh.SshCredentialResolver.resolve(vault, s);
            if (resolved != null && resolved.getCredentials() != null) {
                var cred = resolved.getCredentials();
                row.username = cred.getUsername() != null ? cred.getUsername() : "";
                row.authType = cred.getAuthType() != null ? cred.getAuthType() : "";
                String src = resolved.getSource() != null ? resolved.getSource().name() : "";
                row.source = switch (src) {
                    case "SERVER_ID" -> "Per-Server";
                    case "PROFILE" -> "Custom Profile";
                    case "PROVIDER_PROFILE" -> "Provider Profile";
                    case "PROVIDER_DEFAULT" -> "Provider";
                    case "GLOBAL_PROFILE" -> "Global Profile";
                    case "GLOBAL_DEFAULT" -> "Global";
                    case "HOST_IP" -> "Host Match";
                    case "LABEL_MAP" -> "Label Match";
                    default -> src;
                };
                row.status = "Configured";
            } else {
                row.username = "";
                row.authType = "";
                row.source = "None";
                row.status = "None";
            }
            // Populate profile name from resolution source
            row.profileName = "";
            if (resolved != null && resolved.getSource() != null) {
                String rsrc = resolved.getSource().name();
                if ("PROFILE".equals(rsrc) || "PROVIDER_PROFILE".equals(rsrc) || "GLOBAL_PROFILE".equals(rsrc)) {
                    // Find which profile was resolved for this server
                    if ("PROFILE".equals(rsrc)) {
                        // Custom profile - look up by assignment
                        String assignedPid = vault.getAssignedProfileId(s.getId());
                        if (assignedPid == null && s.getDisplayName() != null) assignedPid = vault.getAssignedProfileId(s.getDisplayName());
                        if (assignedPid != null) {
                            SshCredentialProfile prof = vault.findSshProfile(assignedPid);
                            row.profileName = prof != null ? prof.getName() : "";
                        }
                    } else if ("PROVIDER_PROFILE".equals(rsrc) && s.getProvider() != null) {
                        java.util.List<SshCredentialProfile> provProfs = vault.getProviderProfiles(s.getProvider());
                        for (SshCredentialProfile pp : provProfs) {
                            if (pp.isConfigured()) { row.profileName = pp.getName(); break; }
                        }
                    } else if ("GLOBAL_PROFILE".equals(rsrc)) {
                        java.util.List<SshCredentialProfile> globalProfs = vault.getGlobalProfiles();
                        for (SshCredentialProfile gp : globalProfs) {
                            if (gp.isConfigured()) { row.profileName = gp.getName(); break; }
                        }
                    }
                }
            }
            sshRows.add(row);
        }
        // Search/filter field
        TextField searchField = new TextField();
        searchField.setPromptText("Search servers...");
        searchField.setPrefWidth(300);
        searchField.getStyleClass().add("styled-input");

        javafx.collections.transformation.FilteredList<SshServerRow> filteredRows =
            new javafx.collections.transformation.FilteredList<>(sshRows, p -> true);
        java.util.function.Consumer<String> applyFilter = val -> filteredRows.setPredicate(row -> {
            if (val == null || val.isBlank()) return true;
            String lower = val.toLowerCase();
            return (row.name != null && row.name.toLowerCase().contains(lower)) ||
                   (row.ip != null && row.ip.toLowerCase().contains(lower)) ||
                   (row.provider != null && row.provider.toLowerCase().contains(lower)) ||
                   (row.profileName != null && row.profileName.toLowerCase().contains(lower));
        });
        searchField.textProperty().addListener((obs, old, val) -> applyFilter.accept(val));
        // The header's top-level search field shares state with this inner one
        // so both drive the same FilteredList. Bidirectional bind keeps them
        // visually in sync (typing in either mirrors to the other).
        sshSearchField.textProperty().bindBidirectional(searchField.textProperty());
        // Hide the in-tab field — the header version replaces it. Kept in the
        // scene to preserve any existing focus/listener wiring without
        // ripping out the rest of the tab body.
        searchField.setVisible(false);
        searchField.setManaged(false);
        serverTable.setItems(filteredRows);

        // Row count label
        Label rowCount = new Label(sshRows.size() + " servers");
        rowCount.getStyleClass().add("label-helper");

        // Toolbar below table
        HBox toolbar = new HBox(8);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        Button testSelectedBtn = new Button("Test Selected");
        FontIcon testSelIcon = new FontIcon(FontAwesomeSolid.PLUG);
        testSelIcon.setIconSize(12); testSelIcon.setIconColor(Color.WHITE);
        testSelectedBtn.setGraphic(testSelIcon);
        testSelectedBtn.getStyleClass().addAll("button", "button-success");
        testSelectedBtn.setOnAction(e -> {
            SshServerRow selected = serverTable.getSelectionModel().getSelectedItem();
            if (selected == null || selected.server == null) {
                ToastNotification.warning("Please select a server first");
                return;
            }
            var resolvedCred = com.agency.mtacontrol.service.ssh.SshCredentialResolver.resolve(vault, selected.server);
            if (resolvedCred == null || resolvedCred.getCredentials() == null) {
                ToastNotification.error("No credentials configured for " + selected.name);
                return;
            }
            CompletableFuture.runAsync(() -> {
                var result = new com.agency.mtacontrol.service.ssh.SshConnectionService().testConnection(resolvedCred.getCredentials());
                Platform.runLater(() -> {
                    if (result.connected) {
                        selected.status = "OK";
                        serverTable.refresh();
                        ToastNotification.success("SSH connection OK to " + selected.name);
                    } else {
                        selected.status = "Failed";
                        serverTable.refresh();
                        ToastNotification.error("SSH failed: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(new Exception(result.error)));
                    }
                });
            });
        });

        Button removeOverrideBtn = new Button("Remove Override");
        FontIcon removeIcon = new FontIcon(FontAwesomeSolid.TRASH);
        removeIcon.setIconSize(12); removeIcon.setIconColor(Color.WHITE);
        removeOverrideBtn.setGraphic(removeIcon);
        removeOverrideBtn.getStyleClass().addAll("button", "button-danger");
        removeOverrideBtn.setOnAction(e -> {
            SshServerRow selected = serverTable.getSelectionModel().getSelectedItem();
            if (selected == null || selected.server == null) {
                ToastNotification.warning("Please select a server first");
                return;
            }
            Server srv = selected.server;
            vault.removeCredentialsIf(c -> c instanceof Credentials.SshCredentials ssh
                    && srv.getId() != null && srv.getId().equals(ssh.getServerId()));
            vaultService.saveCurrentVaultAsync();
            ToastNotification.success("Removed per-server override for " + selected.name);
            showSshCredentialManager();
        });

        Button testAllBtn = new Button("Test All Connections");
        FontIcon testAllIcon = new FontIcon(FontAwesomeSolid.PLUG);
        testAllIcon.setIconSize(12); testAllIcon.setIconColor(Color.WHITE);
        testAllBtn.setGraphic(testAllIcon);
        testAllBtn.getStyleClass().addAll("button", "button-primary");
        testAllBtn.setOnAction(e -> testAllSshConnections(allSvrs, serverTable));

        Button bulkAssignBtn = new Button("Assign Profile to All");
        bulkAssignBtn.getStyleClass().addAll("button", "button-primary");
        bulkAssignBtn.setOnAction(e -> {
            List<String> profileNames = new ArrayList<>();
            profileNames.add("\u2014 None \u2014");
            if (vault != null) {
                for (SshCredentialProfile p : vault.getSshProfiles()) {
                    if (p.getScope() == SshCredentialProfile.ProfileScope.CUSTOM) {
                        profileNames.add(p.getName());
                    }
                }
            }
            javafx.scene.control.ChoiceDialog<String> dialog = new javafx.scene.control.ChoiceDialog<>("\u2014 None \u2014", profileNames);
            dialog.setTitle("Bulk Profile Assignment");
            dialog.setHeaderText("Assign a profile to ALL servers");
            dialog.setContentText("Profile:");
            dialog.showAndWait().ifPresent(choice -> {
                if ("\u2014 None \u2014".equals(choice)) return;
                for (SshCredentialProfile p : vault.getSshProfiles()) {
                    if (p.getName().equals(choice)) {
                        for (Server s : allSvrs) {
                            if (s.getId() != null) vault.assignProfileToServer(s.getId(), p.getId());
                            if (s.getDisplayName() != null) vault.assignProfileToServer(s.getDisplayName(), p.getId());
                        }
                        vaultService.saveCurrentVaultAsync();
                        ToastNotification.success("Profile '" + choice + "' assigned to all servers");
                        showSshCredentialManager();
                        break;
                    }
                }
            });
        });

        toolbar.getChildren().addAll(testSelectedBtn, removeOverrideBtn, testAllBtn, bulkAssignBtn);

        // Inline credential form (shown when row selected)
        VBox inlineForm = new VBox(12);
        inlineForm.setPadding(new Insets(16));
        inlineForm.getStyleClass().add("form-section");
        inlineForm.setVisible(false);
        inlineForm.setManaged(false);

        Label formTitle = new Label("Select a server to configure credentials");
        formTitle.getStyleClass().add("form-section-title");

        // Form fields
        TextField srvUsernameField = new TextField();
        srvUsernameField.setPromptText("SSH Username");
        TextField srvPortField = new TextField("22");
        srvPortField.setPromptText("Port");
        srvPortField.setPrefWidth(80);
        ComboBox<String> srvAuthCombo = new ComboBox<>();
        srvAuthCombo.getItems().addAll("SSH Key", "Password");
        srvAuthCombo.setValue("SSH Key");

        // Key section
        VBox srvKeySection = new VBox(8);
        TextArea srvKeyArea = new TextArea();
        srvKeyArea.setPromptText("Paste private key content or browse for file...");
        srvKeyArea.setPrefRowCount(4);
        srvKeyArea.getStyleClass().addAll("styled-textarea", "mono");
        Button srvBrowseBtn = new Button("Browse...");
        srvBrowseBtn.getStyleClass().addAll("button", "button-ghost");
        srvBrowseBtn.setOnAction(ev -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setTitle("Select Private Key File");
            fc.getExtensionFilters().addAll(
                new javafx.stage.FileChooser.ExtensionFilter("Key Files", "*.pem", "*.key", "*.ppk"),
                new javafx.stage.FileChooser.ExtensionFilter("All Files", "*.*"));
            java.io.File file = fc.showOpenDialog(sshPane.getScene().getWindow());
            if (file != null) {
                try { srvKeyArea.setText(java.nio.file.Files.readString(file.toPath())); }
                catch (Exception ex) { ToastNotification.error("Failed to read key: " + ex.getMessage()); }
            }
        });
        PasswordField srvPassphraseField = new PasswordField();
        srvPassphraseField.setPromptText("Key passphrase (if encrypted)");
        HBox keyBrowseRow = new HBox(8, srvKeyArea, srvBrowseBtn);
        HBox.setHgrow(srvKeyArea, Priority.ALWAYS);
        keyBrowseRow.setAlignment(Pos.TOP_LEFT);
        srvKeySection.getChildren().addAll(new Label("Private Key:"), keyBrowseRow, srvPassphraseField);

        // Password section
        VBox srvPasswordSection = new VBox(8);
        PasswordField srvPasswordField = new PasswordField();
        srvPasswordField.setPromptText("SSH Password");
        srvPasswordSection.getChildren().addAll(new Label("Password:"), srvPasswordField);
        srvPasswordSection.setVisible(false);
        srvPasswordSection.setManaged(false);

        srvAuthCombo.setOnAction(ev -> {
            boolean isKey = "SSH Key".equals(srvAuthCombo.getValue());
            srvKeySection.setVisible(isKey); srvKeySection.setManaged(isKey);
            srvPasswordSection.setVisible(!isKey); srvPasswordSection.setManaged(!isKey);
        });

        // Form field row
        HBox formFieldsRow = new HBox(12,
                new VBox(4, new Label("Username:"), srvUsernameField),
                new VBox(4, new Label("Port:"), srvPortField),
                new VBox(4, new Label("Auth Type:"), srvAuthCombo));
        formFieldsRow.setAlignment(Pos.CENTER_LEFT);

        // Profile assignment (only Custom-scope profiles can be manually assigned)
        Label profileLabel = new Label("Assign Profile:");
        profileLabel.getStyleClass().add("label-field");
        ComboBox<String> profileCombo = new ComboBox<>();
        profileCombo.getItems().add("\u2014 None \u2014");
        if (vault != null) {
            for (SshCredentialProfile p : vault.getSshProfiles()) {
                if (p.getScope() == SshCredentialProfile.ProfileScope.CUSTOM) {
                    profileCombo.getItems().add(p.getName() + " (" + p.getUsername() + ")");
                }
            }
        }
        profileCombo.setValue("\u2014 None \u2014");

        Button assignBtn = new Button("Assign Profile");
        assignBtn.getStyleClass().addAll("button", "button-primary");
        assignBtn.setOnAction(ev -> {
            SshServerRow selRow = serverTable.getSelectionModel().getSelectedItem();
            if (selRow == null || selRow.server == null) { ToastNotification.warning("No server selected"); return; }
            String selected = profileCombo.getValue();
            if (selected == null || "\u2014 None \u2014".equals(selected)) {
                // Remove assignment by both ID and name
                if (selRow.server.getId() != null) vault.removeProfileAssignment(selRow.server.getId());
                if (selRow.server.getDisplayName() != null) vault.removeProfileAssignment(selRow.server.getDisplayName());
            } else {
                for (SshCredentialProfile p : vault.getSshProfiles()) {
                    String display = p.getName() + " (" + p.getUsername() + ")";
                    if (display.equals(selected)) {
                        // Remove any per-server override so the profile takes effect
                        // (per-server overrides have higher priority than profiles)
                        String sId = selRow.server.getId();
                        if (sId != null) {
                            vault.removeCredentialsIf(c -> c instanceof Credentials.SshCredentials ssh
                                    && sId.equals(ssh.getServerId()));
                        }
                        // Assign by BOTH serverId AND displayName for reliable resolution
                        if (sId != null) vault.assignProfileToServer(sId, p.getId());
                        if (selRow.server.getDisplayName() != null) vault.assignProfileToServer(selRow.server.getDisplayName(), p.getId());
                        log.info("Assigned profile '{}' to server '{}' (id={}, name={})",
                                p.getName(), selRow.name, selRow.server.getId(), selRow.server.getDisplayName());
                        break;
                    }
                }
            }
            vaultService.saveCurrentVaultAsync();
            ToastNotification.success("Profile assignment updated");
            showSshCredentialManager();
        });

        HBox profileRow = new HBox(8, profileLabel, profileCombo, assignBtn);
        profileRow.setAlignment(Pos.CENTER_LEFT);

        // Save + Test buttons
        Button saveOverrideBtn = new Button("Save Override");
        saveOverrideBtn.getStyleClass().addAll("button", "button-primary");
        Button testConnBtn = new Button("Test Connection");
        testConnBtn.getStyleClass().addAll("button", "button-success");
        HBox formButtons = new HBox(8, saveOverrideBtn, testConnBtn);
        formButtons.setAlignment(Pos.CENTER_LEFT);

        // Collapsible form body
        VBox credFormBody = new VBox(12, formFieldsRow, srvKeySection, srvPasswordSection, profileRow, formButtons);
        credFormBody.setVisible(true);
        credFormBody.setManaged(true);

        Button collapseBtn = new Button("\u25bc Hide Details");
        collapseBtn.getStyleClass().addAll("button", "button-link");
        collapseBtn.setOnAction(ev -> {
            credFormBody.setVisible(!credFormBody.isVisible());
            credFormBody.setManaged(!credFormBody.isManaged());
            collapseBtn.setText(credFormBody.isVisible() ? "\u25bc Hide Details" : "\u25b6 Show Details");
        });

        HBox formHeader = new HBox(8, formTitle, collapseBtn);
        formHeader.setAlignment(Pos.CENTER_LEFT);

        inlineForm.getChildren().addAll(formHeader, credFormBody);

        // Wire up table selection to populate form
        serverTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal == null || newVal.server == null) {
                inlineForm.setVisible(false);
                inlineForm.setManaged(false);
                return;
            }
            inlineForm.setVisible(true);
            inlineForm.setManaged(true);
            formTitle.setText("Credentials for " + newVal.name);

            // Pre-populate with resolved credentials
            var resolvedCred = com.agency.mtacontrol.service.ssh.SshCredentialResolver.resolve(vault, newVal.server);
            if (resolvedCred != null && resolvedCred.getCredentials() != null) {
                var cred = resolvedCred.getCredentials();
                srvUsernameField.setText(cred.getUsername() != null ? cred.getUsername() : "");
                srvPortField.setText(String.valueOf(cred.getPort()));
                boolean isKey = "key".equalsIgnoreCase(cred.getAuthType());
                srvAuthCombo.setValue(isKey ? "SSH Key" : "Password");
                srvKeySection.setVisible(isKey); srvKeySection.setManaged(isKey);
                srvPasswordSection.setVisible(!isKey); srvPasswordSection.setManaged(!isKey);
                if (isKey) {
                    srvKeyArea.setText(cred.getPrivateKey() != null ? cred.getPrivateKey() : "");
                    srvPassphraseField.setText(cred.getPassphrase() != null ? cred.getPassphrase() : "");
                } else {
                    srvPasswordField.setText(cred.getPassword() != null ? cred.getPassword() : "");
                }
            } else {
                srvUsernameField.clear(); srvPortField.setText("22");
                srvAuthCombo.setValue("SSH Key");
                srvKeySection.setVisible(true); srvKeySection.setManaged(true);
                srvPasswordSection.setVisible(false); srvPasswordSection.setManaged(false);
                srvKeyArea.clear(); srvPassphraseField.clear(); srvPasswordField.clear();
            }
            // Pre-select profile assignment AND load profile credentials into form
            String currentProfileId = vault != null ? vault.getAssignedProfileId(newVal.server.getId()) : null;
            if (currentProfileId == null && newVal.server.getDisplayName() != null) {
                currentProfileId = vault.getAssignedProfileId(newVal.server.getDisplayName());
            }
            if (currentProfileId != null) {
                SshCredentialProfile assigned = vault.findSshProfile(currentProfileId);
                if (assigned != null) {
                    profileCombo.setValue(assigned.getName() + " (" + assigned.getUsername() + ")");
                    // OVERRIDE form fields with profile credentials (not global/resolved)
                    srvUsernameField.setText(assigned.getUsername() != null ? assigned.getUsername() : "");
                    srvPortField.setText(String.valueOf(assigned.getPort()));
                    boolean isKey = "key".equalsIgnoreCase(assigned.getAuthType());
                    srvAuthCombo.setValue(isKey ? "SSH Key" : "Password");
                    srvKeySection.setVisible(isKey); srvKeySection.setManaged(isKey);
                    srvPasswordSection.setVisible(!isKey); srvPasswordSection.setManaged(!isKey);
                    if (isKey) {
                        srvKeyArea.setText(assigned.getPrivateKey() != null ? assigned.getPrivateKey() : "");
                        srvPassphraseField.setText(assigned.getPassphrase() != null ? assigned.getPassphrase() : "");
                    } else {
                        srvPasswordField.setText(assigned.getPassword() != null ? assigned.getPassword() : "");
                    }
                } else {
                    profileCombo.setValue("\u2014 None \u2014");
                }
            } else {
                profileCombo.setValue("\u2014 None \u2014");
            }
        });

        // Save Override action
        saveOverrideBtn.setOnAction(ev -> {
            SshServerRow selected = serverTable.getSelectionModel().getSelectedItem();
            if (selected == null || selected.server == null) { ToastNotification.warning("No server selected"); return; }
            Server selectedServer = selected.server;
            boolean isKey = "SSH Key".equals(srvAuthCombo.getValue());

            Credentials.SshCredentials creds = new Credentials.SshCredentials();
            creds.setServerId(selectedServer.getId());
            creds.setHost(selectedServer.getPrimaryPublicIp());
            try { creds.setPort(Integer.parseInt(srvPortField.getText())); } catch (NumberFormatException ex) { creds.setPort(22); }
            creds.setUsername(srvUsernameField.getText());
            creds.setAuthType(isKey ? "key" : "password");
            if (isKey) { creds.setPrivateKey(srvKeyArea.getText()); creds.setPassphrase(srvPassphraseField.getText()); }
            else { creds.setPassword(srvPasswordField.getText()); }

            vault.removeCredentialsIf(c -> c instanceof Credentials.SshCredentials ssh
                    && selectedServer.getId() != null && selectedServer.getId().equals(ssh.getServerId()));
            vault.addCredential(creds);
            vaultService.saveCurrentVaultAsync();
            ToastNotification.success("SSH credentials saved for " + selectedServer.getDisplayName());
            showSshCredentialManager();
        });

        // Test Connection action (per-server)
        testConnBtn.setOnAction(ev -> {
            SshServerRow selRow = serverTable.getSelectionModel().getSelectedItem();
            if (selRow == null || selRow.server == null) { ToastNotification.warning("No server selected"); return; }
            boolean isKey = "SSH Key".equals(srvAuthCombo.getValue());

            Credentials.SshCredentials creds = new Credentials.SshCredentials();
            creds.setHost(selRow.server.getPrimaryPublicIp());
            try { creds.setPort(Integer.parseInt(srvPortField.getText())); } catch (NumberFormatException ex) { creds.setPort(22); }
            creds.setUsername(srvUsernameField.getText());
            creds.setAuthType(isKey ? "key" : "password");
            if (isKey) { creds.setPrivateKey(srvKeyArea.getText()); creds.setPassphrase(srvPassphraseField.getText()); }
            else { creds.setPassword(srvPasswordField.getText()); }

            CompletableFuture.runAsync(() -> {
                var result = new com.agency.mtacontrol.service.ssh.SshConnectionService().testConnection(creds);
                Platform.runLater(() -> {
                    if (result.connected) {
                        selRow.status = "OK";
                        serverTable.refresh();
                        ToastNotification.success("SSH connection OK");
                    } else {
                        selRow.status = "Failed";
                        serverTable.refresh();
                        ToastNotification.error("SSH failed: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(new Exception(result.error)));
                    }
                });
            });
        });

        HBox searchBar = new HBox(12, searchField, rowCount);
        searchBar.setAlignment(Pos.CENTER_LEFT);
        allServersContent.getChildren().addAll(searchBar, serverTable, toolbar, inlineForm);
        ScrollPane allServersScroll = new ScrollPane(allServersContent);
        allServersScroll.setFitToWidth(true);
        allServersScroll.getStyleClass().add("scroll-transparent");
        allServersTab.setContent(allServersScroll);

        // --- TAB 2: Global Default ---
        Tab globalTab = new Tab("Global Default");
        globalTab.setGraphic(createTabIcon(FontAwesomeSolid.GLOBE));
        VBox globalContent = new VBox(16);
        globalContent.setPadding(new Insets(16));
        globalContent.getStyleClass().add("bg-primary");

        Label globalInfo = new Label("Applied to all servers without provider or per-server overrides");
        globalInfo.getStyleClass().add("label-caption");

        Label globalTitle = new Label("Global SSH Default Credentials");
        globalTitle.getStyleClass().add("label-subtitle");

        TextField globalUsernameField = new TextField();
        globalUsernameField.setPromptText("SSH Username");
        TextField globalPortField = new TextField("22");
        globalPortField.setPromptText("Port");
        globalPortField.setPrefWidth(80);
        ComboBox<String> globalAuthCombo = new ComboBox<>();
        globalAuthCombo.getItems().addAll("SSH Key", "Password");
        globalAuthCombo.setValue("SSH Key");

        VBox globalKeySection = buildSshKeySection(sshPane);
        TextArea globalKeyArea = (TextArea) globalKeySection.lookup(".text-area");
        PasswordField globalPassphraseField = (PasswordField) globalKeySection.lookup(".password-field");

        VBox globalPasswordSection = new VBox(8);
        PasswordField globalPasswordField = new PasswordField();
        globalPasswordField.setPromptText("SSH Password");
        globalPasswordSection.getChildren().addAll(new Label("Password:"), globalPasswordField);
        globalPasswordSection.setVisible(false);
        globalPasswordSection.setManaged(false);

        globalAuthCombo.setOnAction(ev -> {
            boolean isKey = "SSH Key".equals(globalAuthCombo.getValue());
            globalKeySection.setVisible(isKey); globalKeySection.setManaged(isKey);
            globalPasswordSection.setVisible(!isKey); globalPasswordSection.setManaged(!isKey);
        });

        // Pre-populate global defaults
        Credentials.SshCredentials globalCreds = vault.getGlobalSshCredentials();
        if (globalCreds != null) {
            globalUsernameField.setText(globalCreds.getUsername() != null ? globalCreds.getUsername() : "");
            globalPortField.setText(String.valueOf(globalCreds.getPort()));
            boolean isKey = "key".equalsIgnoreCase(globalCreds.getAuthType());
            globalAuthCombo.setValue(isKey ? "SSH Key" : "Password");
            globalKeySection.setVisible(isKey); globalKeySection.setManaged(isKey);
            globalPasswordSection.setVisible(!isKey); globalPasswordSection.setManaged(!isKey);
            if (isKey) {
                if (globalKeyArea != null) globalKeyArea.setText(globalCreds.getPrivateKey() != null ? globalCreds.getPrivateKey() : "");
                if (globalPassphraseField != null) globalPassphraseField.setText(globalCreds.getPassphrase() != null ? globalCreds.getPassphrase() : "");
            } else {
                globalPasswordField.setText(globalCreds.getPassword() != null ? globalCreds.getPassword() : "");
            }
        }

        HBox globalFieldsRow = new HBox(12,
                new VBox(4, new Label("Username:"), globalUsernameField),
                new VBox(4, new Label("Port:"), globalPortField),
                new VBox(4, new Label("Auth Type:"), globalAuthCombo));
        globalFieldsRow.setAlignment(Pos.CENTER_LEFT);

        // Test host for global
        TextField globalTestHost = new TextField();
        globalTestHost.setPromptText("Host/IP to test connection");
        HBox globalTestRow = new HBox(8, new Label("Test Host:"), globalTestHost);
        globalTestRow.setAlignment(Pos.CENTER_LEFT);

        Button saveGlobalBtn = new Button("Save Global Default");
        saveGlobalBtn.getStyleClass().addAll("button", "button-primary");
        Button testGlobalBtn = new Button("Test Connection");
        testGlobalBtn.getStyleClass().addAll("button", "button-success");
        HBox globalButtons = new HBox(8, saveGlobalBtn, testGlobalBtn);
        globalButtons.setAlignment(Pos.CENTER_LEFT);

        saveGlobalBtn.setOnAction(ev -> {
            boolean isKey = "SSH Key".equals(globalAuthCombo.getValue());
            Credentials.SshCredentials creds = new Credentials.SshCredentials();
            try { creds.setPort(Integer.parseInt(globalPortField.getText())); } catch (NumberFormatException ex) { creds.setPort(22); }
            creds.setUsername(globalUsernameField.getText());
            creds.setAuthType(isKey ? "key" : "password");
            if (isKey) {
                if (globalKeyArea != null) creds.setPrivateKey(globalKeyArea.getText());
                if (globalPassphraseField != null) creds.setPassphrase(globalPassphraseField.getText());
            } else {
                creds.setPassword(globalPasswordField.getText());
            }
            vault.setGlobalSshCredentials(creds);
            vaultService.saveCurrentVaultAsync();
            ToastNotification.success("Global SSH default credentials saved");
            showSshCredentialManager();
        });

        testGlobalBtn.setOnAction(ev -> {
            String testHost = globalTestHost.getText();
            if (testHost == null || testHost.isBlank()) { ToastNotification.warning("Enter a host/IP to test"); return; }
            boolean isKey = "SSH Key".equals(globalAuthCombo.getValue());
            Credentials.SshCredentials creds = new Credentials.SshCredentials();
            creds.setHost(testHost.trim());
            try { creds.setPort(Integer.parseInt(globalPortField.getText())); } catch (NumberFormatException ex) { creds.setPort(22); }
            creds.setUsername(globalUsernameField.getText());
            creds.setAuthType(isKey ? "key" : "password");
            if (isKey) {
                if (globalKeyArea != null) creds.setPrivateKey(globalKeyArea.getText());
                if (globalPassphraseField != null) creds.setPassphrase(globalPassphraseField.getText());
            } else {
                creds.setPassword(globalPasswordField.getText());
            }
            CompletableFuture.runAsync(() -> {
                var result = new com.agency.mtacontrol.service.ssh.SshConnectionService().testConnection(creds);
                Platform.runLater(() -> {
                    if (result.connected) ToastNotification.success("SSH connection OK to " + testHost);
                    else ToastNotification.error("SSH failed: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(new Exception(result.error)));
                });
            });
        });

        globalContent.getChildren().addAll(globalTitle, globalInfo, globalFieldsRow, globalKeySection, globalPasswordSection, globalTestRow, globalButtons);
        ScrollPane globalScroll = new ScrollPane(globalContent);
        globalScroll.setFitToWidth(true);
        globalScroll.getStyleClass().add("scroll-transparent");
        globalTab.setContent(globalScroll);

        // --- TAB 3: Provider Defaults ---
        Tab providerTab = new Tab("Provider Defaults");
        providerTab.setGraphic(createTabIcon(FontAwesomeSolid.CLOUD));
        VBox providerContent = new VBox(20);
        providerContent.setPadding(new Insets(16));
        providerContent.getStyleClass().add("bg-primary");

        // Build a card for each provider: AWS, Azure, Manual
        com.agency.mtacontrol.model.CloudProvider[] providers = {
            com.agency.mtacontrol.model.CloudProvider.AWS,
            com.agency.mtacontrol.model.CloudProvider.AZURE,
            com.agency.mtacontrol.model.CloudProvider.MANUAL
        };
        String[] defaultUsers = {"ec2-user", "azureuser", "root"};
        FontAwesomeSolid[] provIcons = {FontAwesomeSolid.CLOUD, FontAwesomeSolid.CLOUD, FontAwesomeSolid.SERVER};
        String[] provColors = {AppTheme.ACCENT, AppTheme.INFO, AppTheme.NEUTRAL};

        for (int pi = 0; pi < providers.length; pi++) {
            com.agency.mtacontrol.model.CloudProvider provider = providers[pi];
            String defaultUser = defaultUsers[pi];

            VBox provCard = new VBox(12);
            provCard.setPadding(new Insets(16));
            provCard.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + provColors[pi] +
                    " " + AppTheme.border() + " " + AppTheme.border() + " " + provColors[pi] +
                    "; -fx-border-width: 1 1 1 3; -fx-border-radius: 8; -fx-background-radius: 8;");

            HBox provHeader = new HBox(8);
            provHeader.setAlignment(Pos.CENTER_LEFT);
            FontIcon provIcon = new FontIcon(provIcons[pi]);
            provIcon.setIconSize(18);
            provIcon.setIconColor(Color.web(provColors[pi]));
            Label provLabel = new Label(provider.getDisplayName() + " Default");
            provLabel.getStyleClass().add("label-section-header");
            provHeader.getChildren().addAll(provIcon, provLabel);

            TextField provUsernameField = new TextField();
            provUsernameField.setPromptText("Username (default: " + defaultUser + ")");
            TextField provPortField = new TextField("22");
            provPortField.setPrefWidth(80);
            ComboBox<String> provAuthCombo = new ComboBox<>();
            provAuthCombo.getItems().addAll("SSH Key", "Password");
            provAuthCombo.setValue("SSH Key");

            VBox provKeySection = buildSshKeySection(sshPane);
            TextArea provKeyArea = (TextArea) provKeySection.lookup(".text-area");
            PasswordField provPassphraseField = (PasswordField) provKeySection.lookup(".password-field");

            VBox provPasswordSection = new VBox(8);
            PasswordField provPasswordField = new PasswordField();
            provPasswordField.setPromptText("SSH Password");
            provPasswordSection.getChildren().addAll(new Label("Password:"), provPasswordField);
            provPasswordSection.setVisible(false);
            provPasswordSection.setManaged(false);

            provAuthCombo.setOnAction(ev -> {
                boolean isKey = "SSH Key".equals(provAuthCombo.getValue());
                provKeySection.setVisible(isKey); provKeySection.setManaged(isKey);
                provPasswordSection.setVisible(!isKey); provPasswordSection.setManaged(!isKey);
            });

            // Pre-populate
            Credentials.SshCredentials providerCreds = vault.getProviderSshDefault(provider);
            if (providerCreds != null) {
                provUsernameField.setText(providerCreds.getUsername() != null ? providerCreds.getUsername() : "");
                provPortField.setText(String.valueOf(providerCreds.getPort()));
                boolean isKey = "key".equalsIgnoreCase(providerCreds.getAuthType());
                provAuthCombo.setValue(isKey ? "SSH Key" : "Password");
                provKeySection.setVisible(isKey); provKeySection.setManaged(isKey);
                provPasswordSection.setVisible(!isKey); provPasswordSection.setManaged(!isKey);
                if (isKey) {
                    if (provKeyArea != null) provKeyArea.setText(providerCreds.getPrivateKey() != null ? providerCreds.getPrivateKey() : "");
                    if (provPassphraseField != null) provPassphraseField.setText(providerCreds.getPassphrase() != null ? providerCreds.getPassphrase() : "");
                } else {
                    provPasswordField.setText(providerCreds.getPassword() != null ? providerCreds.getPassword() : "");
                }
            } else {
                provUsernameField.setText(defaultUser);
            }

            HBox provFieldsRow = new HBox(12,
                    new VBox(4, new Label("Username:"), provUsernameField),
                    new VBox(4, new Label("Port:"), provPortField),
                    new VBox(4, new Label("Auth Type:"), provAuthCombo));
            provFieldsRow.setAlignment(Pos.CENTER_LEFT);

            Button saveProvBtn = new Button("Save " + provider.getDisplayName() + " Default");
            saveProvBtn.getStyleClass().addAll("button", "button-primary");
            saveProvBtn.setOnAction(ev -> {
                boolean isKey = "SSH Key".equals(provAuthCombo.getValue());
                Credentials.SshCredentials creds = new Credentials.SshCredentials();
                try { creds.setPort(Integer.parseInt(provPortField.getText())); } catch (NumberFormatException ex) { creds.setPort(22); }
                creds.setUsername(provUsernameField.getText().isBlank() ? defaultUser : provUsernameField.getText());
                creds.setAuthType(isKey ? "key" : "password");
                if (isKey) {
                    if (provKeyArea != null) creds.setPrivateKey(provKeyArea.getText());
                    if (provPassphraseField != null) creds.setPassphrase(provPassphraseField.getText());
                } else {
                    creds.setPassword(provPasswordField.getText());
                }
                vault.setProviderSshDefault(provider, creds);
                vaultService.saveCurrentVaultAsync();
                ToastNotification.success(provider.getDisplayName() + " SSH default saved");
                showSshCredentialManager();
            });

            HBox provButtons = new HBox(8, saveProvBtn);
            provButtons.setAlignment(Pos.CENTER_LEFT);

            provCard.getChildren().addAll(provHeader, provFieldsRow, provKeySection, provPasswordSection, provButtons);
            providerContent.getChildren().add(provCard);
        }

        ScrollPane providerScroll = new ScrollPane(providerContent);
        providerScroll.setFitToWidth(true);
        providerScroll.getStyleClass().add("scroll-transparent");
        providerTab.setContent(providerScroll);

        // --- TAB 4: SSH Profiles ---
        Tab profilesTab = new Tab("SSH Profiles");
        profilesTab.setClosable(false);
        profilesTab.setGraphic(createTabIcon(FontAwesomeSolid.ID_CARD));
        profilesTab.setContent(buildSshProfilesTab(vault, sshPane));

        // Assemble tabs
        tabPane.getTabs().addAll(allServersTab, globalTab, providerTab, profilesTab);

        sshPane.getChildren().addAll(header, statsRow, actionBar, tabPane);

        setContent(new StackPane(sshPane));
        // SSH manager is built inline from many helper methods; skipping detach
        // to avoid extracting all of them. Users can still open it normally.
    }

    /**
     * Quick-create dialog for a new SSH profile. Asks for scope, name,
     * username, port, and auth method up front so the new profile lands in
     * the right list with sensible defaults — replacing the old "create a
     * blank profile, find it, fill it" flow which left users on the wrong tab.
     */
    private void openNewSshProfileDialog(com.agency.mtacontrol.model.Vault vault, VBox parentPane) {
        Dialog<Void> dlg = new Dialog<>();
        dlg.setTitle("New SSH Profile");
        dlg.setHeaderText(null);
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);
        dlg.setResizable(false);
        if (parentPane.getScene() != null) {
            dlg.initOwner(parentPane.getScene().getWindow());
        }

        DialogPane pane = dlg.getDialogPane();
        pane.getStyleClass().add("bg-surface");
        try {
            String css = getClass().getResource("/css/aws-theme.css").toExternalForm();
            if (!pane.getStylesheets().contains(css)) pane.getStylesheets().add(css);
        } catch (Exception ignored) {}

        // Header
        FontIcon icon = new FontIcon(FontAwesomeSolid.KEY);
        icon.setIconSize(20);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));
        Label title = new Label("Create SSH Profile");
        title.getStyleClass().add("dialog-title");
        Label subtitle = new Label("Reusable credentials applied to one or more servers");
        subtitle.getStyleClass().add("dialog-description");
        VBox titleStack = new VBox(2, title, subtitle);
        HBox header = new HBox(12, icon, titleStack);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("dialog-header");
        pane.setHeader(header);

        // Form
        ComboBox<String> scopeCombo = new ComboBox<>();
        scopeCombo.getItems().addAll("Global (fallback for all servers)",
                "AWS provider", "Azure provider", "Manual provider",
                "Custom (assign to specific servers)");
        scopeCombo.setValue("Custom (assign to specific servers)");
        scopeCombo.getStyleClass().add("styled-combo");
        scopeCombo.setMaxWidth(Double.MAX_VALUE);

        TextField nameField = new TextField();
        nameField.setPromptText("e.g. Production keys, AWS bastion");
        nameField.getStyleClass().add("styled-input");

        TextField usernameField = new TextField("root");
        usernameField.getStyleClass().add("styled-input");

        TextField portField = new TextField("22");
        portField.getStyleClass().add("styled-input");
        portField.setPrefWidth(80);

        ComboBox<String> authCombo = new ComboBox<>();
        authCombo.getItems().addAll("Password", "SSH Key");
        authCombo.setValue("Password");
        authCombo.getStyleClass().add("styled-combo");

        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("SSH password");
        passwordField.getStyleClass().add("styled-input");

        TextArea keyArea = new TextArea();
        keyArea.setPromptText("Paste private key content...");
        keyArea.setPrefRowCount(4);
        keyArea.getStyleClass().addAll("styled-textarea", "mono");

        Button browseBtn = new Button("Browse...");
        browseBtn.getStyleClass().addAll("button", "button-ghost");
        browseBtn.setOnAction(ev -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setTitle("Select Private Key File");
            fc.getExtensionFilters().addAll(
                new javafx.stage.FileChooser.ExtensionFilter("Key Files", "*.pem", "*.key", "*.ppk"),
                new javafx.stage.FileChooser.ExtensionFilter("All Files", "*.*"));
            java.io.File file = fc.showOpenDialog(pane.getScene() != null ? pane.getScene().getWindow() : null);
            if (file != null) {
                try { keyArea.setText(java.nio.file.Files.readString(file.toPath())); }
                catch (Exception ex) { ToastNotification.error("Failed to read key: " + ex.getMessage()); }
            }
        });

        PasswordField passphraseField = new PasswordField();
        passphraseField.setPromptText("Key passphrase (if encrypted)");
        passphraseField.getStyleClass().add("styled-input");

        VBox passwordSection = new VBox(6, new Label("Password:"), passwordField);
        VBox keySection = new VBox(6,
                new Label("Private Key:"),
                new HBox(6, keyArea, browseBtn),
                passphraseField);
        HBox.setHgrow(keyArea, Priority.ALWAYS);
        keySection.setVisible(false);
        keySection.setManaged(false);

        authCombo.valueProperty().addListener((o, ov, nv) -> {
            boolean isKey = "SSH Key".equals(nv);
            keySection.setVisible(isKey); keySection.setManaged(isKey);
            passwordSection.setVisible(!isKey); passwordSection.setManaged(!isKey);
        });

        // When scope changes, suggest a sensible default username and pre-fill
        // the name placeholder so the user doesn't have to think about it.
        scopeCombo.valueProperty().addListener((o, ov, nv) -> {
            if (nv == null) return;
            if (nv.startsWith("AWS")) usernameField.setText("ec2-user");
            else if (nv.startsWith("Azure")) usernameField.setText("azureuser");
            else if (nv.startsWith("Manual")) usernameField.setText("root");
            else usernameField.setText("root");
            if (nameField.getText().isBlank()) {
                nameField.setPromptText(switch (nv.split(" ")[0]) {
                    case "Global" -> "e.g. Default key, Master credentials";
                    case "AWS" -> "e.g. AWS bastion, Prod-AWS";
                    case "Azure" -> "e.g. Azure VM key";
                    case "Manual" -> "e.g. Manual servers root";
                    default -> "e.g. Production keys";
                });
            }
        });

        GridPane form = new GridPane();
        form.setHgap(12);
        form.setVgap(10);
        form.setPadding(new Insets(16, 24, 16, 24));
        int r = 0;
        form.add(new Label("Profile scope:"), 0, r); form.add(scopeCombo, 1, r++, 3, 1);
        form.add(new Label("Profile name:"),  0, r); form.add(nameField,  1, r++, 3, 1);
        form.add(new Label("Username:"),      0, r); form.add(usernameField, 1, r);
        form.add(new Label("Port:"),          2, r); form.add(portField, 3, r++);
        form.add(new Label("Auth method:"),   0, r); form.add(authCombo, 1, r++, 3, 1);
        form.add(passwordSection, 0, r++, 4, 1);
        form.add(keySection,      0, r++, 4, 1);
        javafx.scene.layout.ColumnConstraints c0 = new javafx.scene.layout.ColumnConstraints();
        c0.setMinWidth(110);
        javafx.scene.layout.ColumnConstraints c1 = new javafx.scene.layout.ColumnConstraints();
        c1.setHgrow(Priority.ALWAYS); c1.setFillWidth(true);
        javafx.scene.layout.ColumnConstraints c2 = new javafx.scene.layout.ColumnConstraints();
        c2.setMinWidth(50);
        javafx.scene.layout.ColumnConstraints c3 = new javafx.scene.layout.ColumnConstraints();
        c3.setMinWidth(90);
        form.getColumnConstraints().addAll(c0, c1, c2, c3);

        pane.setContent(form);
        pane.setPrefWidth(560);

        ButtonType createType = new ButtonType("Create Profile", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(createType, ButtonType.CANCEL);
        Button createBtn = (Button) pane.lookupButton(createType);
        createBtn.getStyleClass().add("button-primary");

        createBtn.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            String name = nameField.getText() == null ? "" : nameField.getText().trim();
            if (name.isBlank()) {
                ToastNotification.warning("Please give the profile a name");
                nameField.requestFocus();
                ev.consume();
                return;
            }
            String scopeText = scopeCombo.getValue();
            SshCredentialProfile.ProfileScope scope;
            String scopeProvider = null;
            if (scopeText.startsWith("Global")) scope = SshCredentialProfile.ProfileScope.GLOBAL;
            else if (scopeText.startsWith("Custom")) scope = SshCredentialProfile.ProfileScope.CUSTOM;
            else {
                scope = SshCredentialProfile.ProfileScope.PROVIDER;
                if (scopeText.startsWith("AWS")) scopeProvider = "AWS";
                else if (scopeText.startsWith("Azure")) scopeProvider = "AZURE";
                else if (scopeText.startsWith("Manual")) scopeProvider = "MANUAL";
            }
            int port;
            try { port = Integer.parseInt(portField.getText().trim()); }
            catch (NumberFormatException nfe) { port = 22; }

            SshCredentialProfile profile = new SshCredentialProfile(name,
                    usernameField.getText().isBlank() ? "root" : usernameField.getText().trim(), scope);
            if (scopeProvider != null) profile.setScopeProvider(scopeProvider);
            profile.setPort(port);
            if ("SSH Key".equals(authCombo.getValue())) {
                profile.setAuthType("key");
                profile.setPrivateKey(keyArea.getText());
                profile.setPassphrase(passphraseField.getText());
            } else {
                profile.setAuthType("password");
                profile.setPassword(passwordField.getText());
            }
            profile.setPriority(switch (scope) {
                case GLOBAL -> vault.getGlobalProfiles().size();
                case CUSTOM -> vault.getCustomProfiles().size();
                case PROVIDER -> {
                    com.agency.mtacontrol.model.CloudProvider cp =
                            com.agency.mtacontrol.model.CloudProvider.valueOf(profile.getScopeProvider());
                    yield vault.getProviderProfiles(cp).size();
                }
            });

            vault.addSshProfile(profile);
            vaultService.saveCurrentVaultAsync();
            ToastNotification.success("Profile \"" + name + "\" created");
            try {
                com.agency.mtacontrol.security.UserSession.getInstance().audit(
                        com.agency.mtacontrol.security.UserSession.AuditAction.SETTINGS_CHANGE,
                        "SSH profile created: " + name + " (" + scope.name()
                                + (scopeProvider != null ? "/" + scopeProvider : "") + ")");
            } catch (Throwable ignored) {}
            showSshCredentialManager();
        });

        Button cancelBtn = (Button) pane.lookupButton(ButtonType.CANCEL);
        if (cancelBtn != null) cancelBtn.getStyleClass().add("button-ghost");

        dlg.setResultConverter(bt -> null);
        dlg.showAndWait();
    }

    /** Creates a reusable SSH key section with TextArea, Browse button, and passphrase field. */
    private VBox buildSshKeySection(VBox parentPane) {
        VBox keySection = new VBox(8);
        TextArea keyArea = new TextArea();
        keyArea.setPromptText("Paste private key content or browse for file...");
        keyArea.setPrefRowCount(4);
        keyArea.getStyleClass().addAll("styled-textarea", "mono");
        keyArea.getStyleClass().add("text-area"); // for lookup

        Button browseBtn = new Button("Browse...");
        browseBtn.getStyleClass().addAll("button", "button-ghost");
        browseBtn.setOnAction(ev -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setTitle("Select Private Key File");
            fc.getExtensionFilters().addAll(
                new javafx.stage.FileChooser.ExtensionFilter("Key Files", "*.pem", "*.key", "*.ppk"),
                new javafx.stage.FileChooser.ExtensionFilter("All Files", "*.*"));
            java.io.File file = fc.showOpenDialog(parentPane.getScene() != null ? parentPane.getScene().getWindow() : null);
            if (file != null) {
                try { keyArea.setText(java.nio.file.Files.readString(file.toPath())); }
                catch (Exception ex) { ToastNotification.error("Failed to read key: " + ex.getMessage()); }
            }
        });

        PasswordField passphraseField = new PasswordField();
        passphraseField.setPromptText("Key passphrase (if encrypted)");
        passphraseField.getStyleClass().add("password-field"); // for lookup

        HBox keyBrowseRow = new HBox(8, keyArea, browseBtn);
        HBox.setHgrow(keyArea, Priority.ALWAYS);
        keyBrowseRow.setAlignment(Pos.TOP_LEFT);

        keySection.getChildren().addAll(new Label("Private Key:"), keyBrowseRow, passphraseField);
        return keySection;
    }

    /** Creates a small icon for tab headers. */
    private FontIcon createTabIcon(FontAwesomeSolid icon) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(14);
        fi.setIconColor(Color.web(AppTheme.textSecondary()));
        return fi;
    }

    private javafx.scene.Node buildSshProfilesTab(Vault vault, VBox parentPane) {
        VBox content = new VBox(20);
        content.setPadding(new Insets(16));
        content.getStyleClass().add("bg-primary");

        // --- Section 1: Global Profiles ---
        content.getChildren().add(buildScopedProfileSection(
                vault, parentPane,
                "Global Profiles",
                "Applied to all servers as a fallback when no higher-priority credential matches",
                FontAwesomeSolid.GLOBE, AppTheme.INFO,
                SshCredentialProfile.ProfileScope.GLOBAL, null,
                vault != null ? vault.getGlobalProfiles() : java.util.List.of()));

        // --- Section 2: Provider Profiles ---
        VBox providerSection = new VBox(12);
        Label provSectionTitle = new Label("Provider Profiles");
        provSectionTitle.getStyleClass().add("label-subtitle");
        Label provSectionSub = new Label("Applied to all servers of a specific cloud provider");
        provSectionSub.getStyleClass().add("label-caption");
        providerSection.getChildren().addAll(provSectionTitle, provSectionSub);

        com.agency.mtacontrol.model.CloudProvider[] providers = {
            com.agency.mtacontrol.model.CloudProvider.AWS,
            com.agency.mtacontrol.model.CloudProvider.AZURE,
            com.agency.mtacontrol.model.CloudProvider.MANUAL
        };
        FontAwesomeSolid[] provIcons = {FontAwesomeSolid.CLOUD, FontAwesomeSolid.CLOUD, FontAwesomeSolid.SERVER};
        String[] provColors = {AppTheme.ACCENT, AppTheme.INFO, AppTheme.NEUTRAL};

        for (int pi = 0; pi < providers.length; pi++) {
            com.agency.mtacontrol.model.CloudProvider provider = providers[pi];
            java.util.List<SshCredentialProfile> provProfiles = vault != null
                    ? vault.getProviderProfiles(provider) : java.util.List.of();

            providerSection.getChildren().add(buildScopedProfileSection(
                    vault, parentPane,
                    provider.getDisplayName(),
                    null,
                    provIcons[pi], provColors[pi],
                    SshCredentialProfile.ProfileScope.PROVIDER, provider.name(),
                    provProfiles));
        }
        content.getChildren().add(providerSection);

        // --- Section 3: Custom Profiles ---
        content.getChildren().add(buildScopedProfileSection(
                vault, parentPane,
                "Custom Profiles",
                "Manually assigned to specific servers",
                FontAwesomeSolid.ID_CARD, AppTheme.PRIMARY,
                SshCredentialProfile.ProfileScope.CUSTOM, null,
                vault != null ? vault.getCustomProfiles() : java.util.List.of()));

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("scroll-transparent");
        return scroll;
    }

    /**
     * Build a collapsible section for a given scope with its profile cards and an "Add" button.
     */
    private VBox buildScopedProfileSection(Vault vault, VBox parentPane,
                                            String title, String subtitle,
                                            FontAwesomeSolid icon, String accentColor,
                                            SshCredentialProfile.ProfileScope scope, String scopeProvider,
                                            java.util.List<SshCredentialProfile> profiles) {
        VBox section = new VBox(10);
        section.setPadding(new Insets(12));
        section.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + accentColor +
                " " + AppTheme.border() + " " + AppTheme.border() + " " + accentColor +
                "; -fx-border-width: 1 1 1 3; -fx-border-radius: 8; -fx-background-radius: 8;");

        // Section header
        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        FontIcon sIcon = new FontIcon(icon);
        sIcon.setIconSize(16);
        sIcon.setIconColor(Color.web(accentColor));
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-section-header");

        Label countLabel = new Label(profiles.size() + " profile(s)");
        countLabel.setStyle("-fx-background-color: " + accentColor + "22; -fx-text-fill: " + accentColor +
                "; -fx-padding: 2 8; -fx-background-radius: 10; -fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-font-weight: 600;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button addBtn = new Button("+ Add Profile");
        addBtn.setStyle("-fx-background-color: " + accentColor + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-padding: 4 12; -fx-background-radius: 4; -fx-cursor: hand;");
        addBtn.setOnAction(e -> {
            if (vault == null) { ToastNotification.error("No vault available"); return; }
            String defaultUser = "root";
            if (scopeProvider != null) {
                if ("AWS".equalsIgnoreCase(scopeProvider)) defaultUser = "ec2-user";
                else if ("AZURE".equalsIgnoreCase(scopeProvider)) defaultUser = "azureuser";
            }
            SshCredentialProfile newProfile = new SshCredentialProfile("New " + title.replace(" Profiles", "").replace("Profiles", "").trim() + " Profile", defaultUser, scope);
            if (scopeProvider != null) newProfile.setScopeProvider(scopeProvider);
            newProfile.setPriority(profiles.size()); // append at end
            vault.addSshProfile(newProfile);
            vaultService.saveCurrentVaultAsync();
            showSshCredentialManager();
        });

        header.getChildren().addAll(sIcon, titleLabel, countLabel, spacer, addBtn);
        section.getChildren().add(header);

        if (subtitle != null && !subtitle.isEmpty()) {
            Label sub = new Label(subtitle);
            sub.getStyleClass().add("label-helper");
            section.getChildren().add(sub);
        }

        // Profile cards body (collapsible)
        VBox body = new VBox(8);
        if (profiles.isEmpty()) {
            Label empty = new Label("No profiles yet. Click '+ Add Profile' to create one.");
            empty.getStyleClass().add("label-helper");
            body.getChildren().add(empty);
        } else {
            for (SshCredentialProfile profile : profiles) {
                body.getChildren().add(buildProfileCard(profile, vault, parentPane));
            }
        }
        section.getChildren().add(body);

        // Collapse toggle
        Button collapseBtn = new Button(profiles.isEmpty() ? "\u25b6 Expand" : "\u25bc Collapse");
        collapseBtn.getStyleClass().addAll("button", "button-link");
        collapseBtn.setOnAction(ev -> {
            body.setVisible(!body.isVisible());
            body.setManaged(!body.isManaged());
            collapseBtn.setText(body.isVisible() ? "\u25bc Collapse" : "\u25b6 Expand");
        });
        // Insert collapse toggle right after header
        section.getChildren().add(1, collapseBtn);

        return section;
    }

    private VBox buildProfileCard(SshCredentialProfile profile, Vault vault, VBox parentPane) {
        VBox card = new VBox(10);
        card.setPadding(new Insets(12));
        card.getStyleClass().add("card-flat");

        // --- Header Row 1: name + scope badge + coverage ---
        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);

        TextField nameField = new TextField(profile.getName());
        nameField.getStyleClass().add("styled-input");
        nameField.setPrefWidth(220);

        // Scope badge
        String scopeColor = switch (profile.getScope()) {
            case GLOBAL -> AppTheme.INFO;
            case PROVIDER -> AppTheme.ACCENT;
            case CUSTOM -> "#8B5CF6";
        };
        String scopeText = profile.getScope().getDisplayName();
        if (profile.getScope() == SshCredentialProfile.ProfileScope.PROVIDER && profile.getScopeProvider() != null) {
            try {
                scopeText += " / " + com.agency.mtacontrol.model.CloudProvider.valueOf(profile.getScopeProvider()).getDisplayName();
            } catch (Exception ignored) {
                scopeText += " / " + profile.getScopeProvider();
            }
        }
        Label scopeBadge = new Label(scopeText);
        scopeBadge.setStyle("-fx-background-color: " + scopeColor + "22; -fx-text-fill: " + scopeColor +
                "; -fx-padding: 2 8; -fx-background-radius: 10; -fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-font-weight: 600;");

        // Priority badge
        Label priorityLabel = new Label("#" + (profile.getPriority() + 1));
        priorityLabel.setStyle("-fx-background-color: " + AppTheme.textTertiary() + "22; -fx-text-fill: " +
                AppTheme.textTertiary() + "; -fx-padding: 2 6; -fx-background-radius: 10; -fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-font-weight: 600;");
        priorityLabel.setTooltip(new Tooltip("Priority #" + (profile.getPriority() + 1) + " within scope (lower = higher priority)"));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Coverage / assigned count badge
        java.util.List<Server> allSvrs = getAllCombinedServers();
        long assignedCount = vault.getServerProfileAssignments().values().stream()
            .filter(pid -> profile.getId().equals(pid)).count();
        String coverageText;
        if (profile.getScope() == SshCredentialProfile.ProfileScope.CUSTOM) {
            coverageText = assignedCount + " server(s) assigned";
        } else if (profile.getScope() == SshCredentialProfile.ProfileScope.GLOBAL) {
            coverageText = "covers " + allSvrs.size() + " server(s)";
        } else if (profile.getScope() == SshCredentialProfile.ProfileScope.PROVIDER && profile.getScopeProvider() != null) {
            long c = allSvrs.stream()
                .filter(s -> s.getProvider() != null && profile.getScopeProvider().equalsIgnoreCase(s.getProvider().name()))
                .count();
            coverageText = "covers " + c + " server(s)";
        } else {
            coverageText = "";
        }
        Label countBadge = new Label(coverageText);
        countBadge.setStyle("-fx-background-color: " + scopeColor + "22; -fx-text-fill: " + scopeColor +
            "; -fx-padding: 2 8; -fx-background-radius: 10; -fx-font-size: " + (int)AppTheme.FONT_XXS + "px;");

        header.getChildren().addAll(nameField, scopeBadge, priorityLabel, spacer, countBadge);

        // --- Header Row 2: action buttons ---
        HBox actionBar = new HBox(6);
        actionBar.setAlignment(Pos.CENTER_LEFT);

        // Move Up / Down priority
        Button moveUpBtn = new Button("\u25b2");
        moveUpBtn.setTooltip(new Tooltip("Move up (higher priority)"));
        moveUpBtn.getStyleClass().addAll("button", "button-ghost");
        moveUpBtn.setDisable(profile.getPriority() <= 0);
        moveUpBtn.setOnAction(e -> {
            // Swap priority with the profile above
            java.util.List<SshCredentialProfile> siblings = vault.getProfilesByScope(profile.getScope()).stream()
                .filter(p -> profile.getScope() != SshCredentialProfile.ProfileScope.PROVIDER
                        || (profile.getScopeProvider() != null && profile.getScopeProvider().equalsIgnoreCase(p.getScopeProvider())))
                .sorted(java.util.Comparator.comparingInt(SshCredentialProfile::getPriority))
                .collect(java.util.stream.Collectors.toList());
            int idx = -1;
            for (int i = 0; i < siblings.size(); i++) {
                if (siblings.get(i).getId().equals(profile.getId())) { idx = i; break; }
            }
            if (idx > 0) {
                SshCredentialProfile above = siblings.get(idx - 1);
                int tmp = profile.getPriority();
                profile.setPriority(above.getPriority());
                above.setPriority(tmp);
                vaultService.saveCurrentVaultAsync();
                showSshCredentialManager();
            }
        });

        Button moveDownBtn = new Button("\u25bc");
        moveDownBtn.setTooltip(new Tooltip("Move down (lower priority)"));
        moveDownBtn.getStyleClass().addAll("button", "button-ghost");
        moveDownBtn.setOnAction(e -> {
            java.util.List<SshCredentialProfile> siblings = vault.getProfilesByScope(profile.getScope()).stream()
                .filter(p -> profile.getScope() != SshCredentialProfile.ProfileScope.PROVIDER
                        || (profile.getScopeProvider() != null && profile.getScopeProvider().equalsIgnoreCase(p.getScopeProvider())))
                .sorted(java.util.Comparator.comparingInt(SshCredentialProfile::getPriority))
                .collect(java.util.stream.Collectors.toList());
            int idx = -1;
            for (int i = 0; i < siblings.size(); i++) {
                if (siblings.get(i).getId().equals(profile.getId())) { idx = i; break; }
            }
            if (idx >= 0 && idx < siblings.size() - 1) {
                SshCredentialProfile below = siblings.get(idx + 1);
                int tmp = profile.getPriority();
                profile.setPriority(below.getPriority());
                below.setPriority(tmp);
                vaultService.saveCurrentVaultAsync();
                showSshCredentialManager();
            }
        });

        // Duplicate
        Button dupBtn = new Button("Duplicate");
        FontIcon dupIcon = new FontIcon(FontAwesomeSolid.CLONE);
        dupIcon.setIconSize(10); dupIcon.setIconColor(Color.web(AppTheme.textSecondary()));
        dupBtn.setGraphic(dupIcon);
        dupBtn.getStyleClass().addAll("button", "button-ghost");
        dupBtn.setOnAction(e -> {
            SshCredentialProfile dup = new SshCredentialProfile(profile.getName() + " (Copy)", profile.getUsername(), profile.getScope());
            dup.setScopeProvider(profile.getScopeProvider());
            dup.setPort(profile.getPort());
            dup.setAuthType(profile.getAuthType());
            dup.setPrivateKey(profile.getPrivateKey());
            dup.setPassphrase(profile.getPassphrase());
            dup.setPassword(profile.getPassword());
            dup.setDescription(profile.getDescription());
            dup.setColor(profile.getColor());
            dup.setPriority(profile.getPriority() + 1);
            // Shift priorities of profiles below
            for (SshCredentialProfile p : vault.getSshProfiles()) {
                if (p.getScope() == profile.getScope() && p.getPriority() > profile.getPriority()
                        && !p.getId().equals(profile.getId())) {
                    p.setPriority(p.getPriority() + 1);
                }
            }
            vault.addSshProfile(dup);
            vaultService.saveCurrentVaultAsync();
            ToastNotification.success("Profile duplicated as '" + dup.getName() + "'");
            showSshCredentialManager();
        });

        // Test Connection
        Button testBtn = new Button("Test");
        FontIcon testIcon = new FontIcon(FontAwesomeSolid.PLUG);
        testIcon.setIconSize(10); testIcon.setIconColor(Color.web(AppTheme.SUCCESS));
        testBtn.setGraphic(testIcon);
        testBtn.getStyleClass().addAll("button", "button-ghost");
        testBtn.setOnAction(e -> {
            // Pick the first server that would use this profile to test
            Server testServer = null;
            if (profile.getScope() == SshCredentialProfile.ProfileScope.CUSTOM) {
                // Find a server assigned to this profile
                for (var entry : vault.getServerProfileAssignments().entrySet()) {
                    if (profile.getId().equals(entry.getValue())) {
                        for (Server s : allSvrs) {
                            if (entry.getKey().equals(s.getId()) || entry.getKey().equals(s.getDisplayName())) {
                                testServer = s; break;
                            }
                        }
                        if (testServer != null) break;
                    }
                }
            } else if (profile.getScope() == SshCredentialProfile.ProfileScope.PROVIDER && profile.getScopeProvider() != null) {
                for (Server s : allSvrs) {
                    if (s.getProvider() != null && profile.getScopeProvider().equalsIgnoreCase(s.getProvider().name())) {
                        testServer = s; break;
                    }
                }
            } else {
                // Global — pick first server with a public IP
                for (Server s : allSvrs) {
                    if (s.getPrimaryPublicIp() != null) { testServer = s; break; }
                }
            }
            if (testServer == null) {
                ToastNotification.warning("No matching server found to test this profile");
                return;
            }
            String host = com.agency.mtacontrol.service.ssh.SshCredentialResolver.resolveHost(testServer);
            if (host == null || host.isBlank()) {
                ToastNotification.warning("No host/IP available for test server");
                return;
            }
            Credentials.SshCredentials testCreds = profile.toCredentials(host);
            ToastNotification.info("Testing SSH to " + host + "...");
            Server finalTestServer = testServer;
            CompletableFuture.runAsync(() -> {
                var result = new com.agency.mtacontrol.service.ssh.SshConnectionService().testConnection(testCreds);
                Platform.runLater(() -> {
                    if (result.connected) {
                        ToastNotification.success("SSH OK to " + finalTestServer.getDisplayName() + " (" + host + ")");
                    } else {
                        ToastNotification.error("SSH failed to " + host + ": " +
                                com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(new Exception(result.error)));
                    }
                });
            });
        });

        Region actionSpacer = new Region();
        HBox.setHgrow(actionSpacer, Priority.ALWAYS);

        // Delete
        Button deleteBtn = new Button("Delete");
        FontIcon delIcon = new FontIcon(FontAwesomeSolid.TRASH);
        delIcon.setIconSize(10); delIcon.setIconColor(Color.WHITE);
        deleteBtn.setGraphic(delIcon);
        deleteBtn.getStyleClass().addAll("button", "button-danger");
        PermissionGuard.guard(deleteBtn, Permission.SSH_MANAGE, "delete SSH profile", () -> {
            // Transparent staleness handling: if disk is newer than memory,
            // silently reload first, then check the profile still exists, then
            // delete it. Deleting an SSH profile is low-risk (the profile is
            // a reusable credential bundle, not user-impacting state), so the
            // old scary "Vault Changed Externally" prompt was overkill — and
            // it triggered constantly during normal team activity since any
            // teammate's push would race our delete click.
            String pname = profile.getName();
            if (vaultService.isVaultStale()) {
                com.agency.mtacontrol.model.Vault fresh = vaultService.reloadFromDisk();
                if (fresh != null && fresh.findSshProfile(profile.getId()) == null) {
                    ToastNotification.info("Profile '" + pname + "' was already removed by a teammate");
                    showSshCredentialManager();
                    return;
                }
            }
            vault.removeSshProfile(profile.getId());
            vaultService.saveCurrentVaultAsync();
            ToastNotification.success("Profile '" + pname + "' deleted");
            showSshCredentialManager();
        });

        actionBar.getChildren().addAll(moveUpBtn, moveDownBtn, dupBtn, testBtn, actionSpacer, deleteBtn);

        // --- Form fields: Username, Port, Auth Type ---
        HBox formRow = new HBox(12);
        formRow.setAlignment(Pos.CENTER_LEFT);

        TextField userField = new TextField(profile.getUsername() != null ? profile.getUsername() : "root");
        userField.setPromptText("Username");
        userField.setPrefWidth(150);

        TextField portField = new TextField(String.valueOf(profile.getPort()));
        portField.setPromptText("Port");
        portField.setPrefWidth(60);

        ComboBox<String> authCombo = new ComboBox<>();
        authCombo.getItems().addAll("SSH Key", "Password");
        authCombo.setValue("key".equals(profile.getAuthType()) ? "SSH Key" : "Password");

        formRow.getChildren().addAll(
            new Label("Username:"), userField, new Label("Port:"), portField, new Label("Auth:"), authCombo);

        // Key section
        VBox keySection = new VBox(8);
        TextArea keyArea = new TextArea(profile.getPrivateKey() != null ? profile.getPrivateKey() : "");
        keyArea.setPromptText("Paste private key or browse...");
        keyArea.setPrefRowCount(3);
        keyArea.getStyleClass().addAll("styled-textarea", "mono");

        Button browseBtn = new Button("Browse...");
        browseBtn.getStyleClass().addAll("button", "button-ghost");
        browseBtn.setOnAction(ev -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setTitle("Select Private Key");
            fc.getExtensionFilters().addAll(
                new javafx.stage.FileChooser.ExtensionFilter("Key Files", "*.pem", "*.key", "*.ppk"),
                new javafx.stage.FileChooser.ExtensionFilter("All Files", "*.*"));
            java.io.File file = fc.showOpenDialog(parentPane.getScene() != null ? parentPane.getScene().getWindow() : null);
            if (file != null) {
                try { keyArea.setText(java.nio.file.Files.readString(file.toPath())); } catch (Exception ex) {
                    ToastNotification.error("Failed to read key: " + ex.getMessage());
                }
            }
        });

        PasswordField passphraseField = new PasswordField();
        passphraseField.setPromptText("Key passphrase (if encrypted)");
        passphraseField.setText(profile.getPassphrase() != null ? profile.getPassphrase() : "");

        HBox keyBrowseRow = new HBox(8, keyArea, browseBtn);
        HBox.setHgrow(keyArea, Priority.ALWAYS);
        keyBrowseRow.setAlignment(Pos.TOP_LEFT);
        keySection.getChildren().addAll(new Label("Private Key:"), keyBrowseRow, passphraseField);

        // Password section
        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("SSH Password");
        passwordField.setText(profile.getPassword() != null ? profile.getPassword() : "");
        VBox passwordSection = new VBox(4, new Label("Password:"), passwordField);

        boolean isKey = "SSH Key".equals(authCombo.getValue());
        keySection.setVisible(isKey); keySection.setManaged(isKey);
        passwordSection.setVisible(!isKey); passwordSection.setManaged(!isKey);
        authCombo.setOnAction(ev -> {
            boolean k = "SSH Key".equals(authCombo.getValue());
            keySection.setVisible(k); keySection.setManaged(k);
            passwordSection.setVisible(!k); passwordSection.setManaged(!k);
        });

        // --- Assigned Servers section (Custom profiles only) ---
        VBox assignedServersSection = new VBox(6);
        if (profile.getScope() == SshCredentialProfile.ProfileScope.CUSTOM) {
            Label assignedLabel = new Label("Assigned Servers:");
            assignedLabel.getStyleClass().add("label-field");

            FlowPane serverChips = new FlowPane(6, 4);
            java.util.List<String> assignedServerKeys = new java.util.ArrayList<>();
            for (var entry : vault.getServerProfileAssignments().entrySet()) {
                if (profile.getId().equals(entry.getValue())) {
                    assignedServerKeys.add(entry.getKey());
                }
            }
            // Resolve server names and show as chips with remove button
            java.util.Set<String> shownServers = new java.util.LinkedHashSet<>();
            for (String key : assignedServerKeys) {
                for (Server s : allSvrs) {
                    if (key.equals(s.getId()) || key.equals(s.getDisplayName())) {
                        if (shownServers.add(s.getDisplayName())) {
                            String sName = s.getDisplayName();
                            String sIp = s.getPrimaryPublicIp() != null ? s.getPrimaryPublicIp() : "";
                            HBox chip = new HBox(4);
                            chip.setAlignment(Pos.CENTER_LEFT);
                            chip.setStyle("-fx-background-color: " + scopeColor + "15; -fx-border-color: " + scopeColor + "44; " +
                                "-fx-border-radius: 12; -fx-background-radius: 12; -fx-padding: 2 8;");
                            Label chipLabel = new Label(sName + (sIp.isEmpty() ? "" : " (" + sIp + ")"));
                            chipLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
                            Button chipRemove = new Button("\u00d7");
                            chipRemove.setStyle("-fx-background-color: transparent; -fx-text-fill: " + AppTheme.DANGER +
                                "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-padding: 0 2; -fx-cursor: hand;");
                            chipRemove.setTooltip(new Tooltip("Remove assignment"));
                            chipRemove.setOnAction(ev -> {
                                vault.removeProfileAssignment(s.getId());
                                vault.removeProfileAssignment(s.getDisplayName());
                                vaultService.saveCurrentVaultAsync();
                                ToastNotification.success("Removed " + sName + " from profile");
                                showSshCredentialManager();
                            });
                            chip.getChildren().addAll(chipLabel, chipRemove);
                            serverChips.getChildren().add(chip);
                        }
                    }
                }
            }
            if (serverChips.getChildren().isEmpty()) {
                Label noServers = new Label("No servers assigned yet. Use the All Servers tab to assign.");
                noServers.getStyleClass().add("label-helper");
                serverChips.getChildren().add(noServers);
            }

            // Quick-assign button
            Button quickAssignBtn = new Button("+ Assign Server");
            quickAssignBtn.setStyle("-fx-background-color: " + scopeColor + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-padding: 2 8; -fx-background-radius: 4; -fx-cursor: hand;");
            quickAssignBtn.setOnAction(ev -> {
                // Build list of unassigned servers (or servers assigned to other profiles)
                java.util.List<String> available = new java.util.ArrayList<>();
                for (Server s : allSvrs) {
                    String name = s.getDisplayName();
                    String existingPid = vault.getAssignedProfileId(s.getId());
                    if (existingPid == null && s.getDisplayName() != null)
                        existingPid = vault.getAssignedProfileId(s.getDisplayName());
                    if (!profile.getId().equals(existingPid)) {
                        String ip = s.getPrimaryPublicIp() != null ? " (" + s.getPrimaryPublicIp() + ")" : "";
                        available.add(name + ip);
                    }
                }
                if (available.isEmpty()) {
                    ToastNotification.info("All servers are already assigned to this profile");
                    return;
                }
                javafx.scene.control.ChoiceDialog<String> dialog = new javafx.scene.control.ChoiceDialog<>(available.get(0), available);
                dialog.setTitle("Assign Server");
                dialog.setHeaderText("Select a server to assign to '" + profile.getName() + "'");
                dialog.setContentText("Server:");
                dialog.showAndWait().ifPresent(choice -> {
                    // Find the server by display name
                    String selectedName = choice.replaceAll("\\s*\\(.*\\)$", "").trim();
                    for (Server s : allSvrs) {
                        if (selectedName.equals(s.getDisplayName())) {
                            // Remove any existing per-server override
                            if (s.getId() != null) {
                                vault.removeCredentialsIf(c -> c instanceof Credentials.SshCredentials ssh
                                        && s.getId().equals(ssh.getServerId()));
                            }
                            if (s.getId() != null) vault.assignProfileToServer(s.getId(), profile.getId());
                            if (s.getDisplayName() != null) vault.assignProfileToServer(s.getDisplayName(), profile.getId());
                            break;
                        }
                    }
                    vaultService.saveCurrentVaultAsync();
                    ToastNotification.success("Server assigned to '" + profile.getName() + "'");
                    showSshCredentialManager();
                });
            });

            assignedServersSection.getChildren().addAll(assignedLabel, serverChips, quickAssignBtn);
        }

        // --- Save button (refreshes the page) ---
        Button saveBtn = new Button("Save Profile");
        FontIcon saveIcon = new FontIcon(FontAwesomeSolid.SAVE);
        saveIcon.setIconSize(12); saveIcon.setIconColor(Color.WHITE);
        saveBtn.setGraphic(saveIcon);
        saveBtn.getStyleClass().addAll("button", "button-primary");
        PermissionGuard.guard(saveBtn, Permission.SSH_MANAGE, "save SSH profile", () -> {
            profile.setName(nameField.getText());
            profile.setUsername(userField.getText());
            try { profile.setPort(Integer.parseInt(portField.getText())); } catch (Exception ex) { profile.setPort(22); }
            profile.setAuthType("SSH Key".equals(authCombo.getValue()) ? "key" : "password");
            profile.setPrivateKey(keyArea.getText());
            profile.setPassphrase(passphraseField.getText());
            profile.setPassword(passwordField.getText());
            vaultService.saveCurrentVaultAsync();
            ToastNotification.success("Profile '" + profile.getName() + "' saved");
            showSshCredentialManager();
        });

        card.getChildren().addAll(header, actionBar, formRow, keySection, passwordSection);
        if (!assignedServersSection.getChildren().isEmpty()) {
            card.getChildren().add(assignedServersSection);
        }
        card.getChildren().add(saveBtn);
        return card;
    }

    private static class SshServerRow {
        Server server;
        String name, ip, provider, username, authType, source, status, profileName;
    }

    private VBox createSshStatCard(String label, String value, String color) {
        VBox card = new VBox(4);
        card.setAlignment(javafx.geometry.Pos.CENTER);
        card.setPadding(new Insets(12, 20, 12, 20));
        card.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + color + " " +
                AppTheme.border() + " " + AppTheme.border() + " " + color + "; " +
                "-fx-border-width: 1 1 1 3; -fx-border-radius: 8; -fx-background-radius: 8;");
        Label valLabel = new Label(value);
        valLabel.getStyleClass().add("label-page-header");
        Label nameLabel = new Label(label);
        nameLabel.getStyleClass().add("label-helper");
        card.getChildren().addAll(valLabel, nameLabel);
        return card;
    }

    private TableView<SshServerRow> sshTable;

    private void testSingleServer(SshServerRow row, TableView<SshServerRow> table) {
        ToastNotification.info("Testing SSH to " + row.name + "...");
        CompletableFuture.runAsync(() -> {
            var resolved = com.agency.mtacontrol.service.ssh.SshCredentialResolver.resolve(vaultService.getCurrentVault(), row.server);
            if (resolved == null || resolved.getCredentials() == null) {
                Platform.runLater(() -> { row.status = "None"; table.refresh(); ToastNotification.error("No credentials for " + row.name); });
                return;
            }
            try {
                var result = new com.agency.mtacontrol.service.ssh.SshConnectionService().testConnection(resolved.getCredentials());
                Platform.runLater(() -> {
                    row.status = result.connected ? "OK" : "Failed";
                    table.refresh();
                    if (result.connected) ToastNotification.success(row.name + ": SSH OK");
                    else ToastNotification.error(row.name + ": " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(new Exception(result.error)));
                });
            } catch (Exception ex) {
                Platform.runLater(() -> { row.status = "Failed"; table.refresh(); ToastNotification.error(row.name + ": " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(ex)); });
            }
        });
    }

    private void testAllSshConnections(List<Server> servers, TableView<SshServerRow> table) {
        ToastNotification.info("Testing SSH connections for " + servers.size() + " servers...");
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
            java.util.concurrent.atomic.AtomicInteger ok = new java.util.concurrent.atomic.AtomicInteger(0);
            java.util.concurrent.atomic.AtomicInteger fail = new java.util.concurrent.atomic.AtomicInteger(0);

            for (int i = 0; i < servers.size(); i++) {
                Server s = servers.get(i);
                var resolved = com.agency.mtacontrol.service.ssh.SshCredentialResolver.resolve(vault, s);
                if (resolved == null || resolved.getCredentials() == null) {
                    fail.incrementAndGet();
                    int idx = i;
                    Platform.runLater(() -> {
                        if (idx < table.getItems().size()) {
                            table.getItems().get(idx).status = "None";
                            table.refresh();
                        }
                    });
                    continue;
                }
                try {
                    var result = new com.agency.mtacontrol.service.ssh.SshConnectionService()
                            .testConnection(resolved.getCredentials());
                    int idx = i;
                    if (result.connected) {
                        ok.incrementAndGet();
                        Platform.runLater(() -> {
                            if (idx < table.getItems().size()) {
                                table.getItems().get(idx).status = "OK";
                                table.refresh();
                            }
                        });
                    } else {
                        fail.incrementAndGet();
                        Platform.runLater(() -> {
                            if (idx < table.getItems().size()) {
                                table.getItems().get(idx).status = "Failed";
                                table.refresh();
                            }
                        });
                    }
                } catch (Exception ex) {
                    fail.incrementAndGet();
                    int idx = i;
                    Platform.runLater(() -> {
                        if (idx < table.getItems().size()) {
                            table.getItems().get(idx).status = "Failed";
                            table.refresh();
                        }
                    });
                }
            }

            int okCount = ok.get(), failCount = fail.get();
            Platform.runLater(() -> {
                if (failCount == 0) {
                    ToastNotification.success("All " + okCount + " SSH connections OK");
                } else {
                    ToastNotification.warning(okCount + " OK, " + failCount + " failed");
                }
                table.refresh();
            });
        });
    }

    private VBox createQuickInfoCard(String title, String description, FontAwesomeSolid icon, String color) {
        VBox card = new VBox(8);
        card.setMinWidth(200);
        card.setPrefWidth(220);
        card.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() +
            "; -fx-border-radius: 12; -fx-background-radius: 12; -fx-padding: 16; -fx-effect: " + AppTheme.SHADOW_XS + ";");

        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(20);
        fi.setIconColor(Color.web(color));

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-section-header");

        Label descLabel = new Label(description);
        descLabel.getStyleClass().add("label-caption");
        descLabel.setWrapText(true);

        card.getChildren().addAll(fi, titleLabel, descLabel);
        return card;
    }

    private void showBulkOperations() {
        selectNavItem(bulkOpsNav);
        breadcrumbNav.setPath("Operations", "Bulk Operations");
        setContent(buildBulkOpsView());
        enableDetach("bulk-ops", "Bulk Operations", this::buildBulkOpsView);
    }

    private void showAutomation() {
        selectNavItem(automationNav);
        breadcrumbNav.setPath("Operations", "Automation");
        AutomationPanel automationPanel = new AutomationPanel(workflowService);
        setContent(automationPanel);
        enableDetach("automation", "Automation",
                () -> new AutomationPanel(workflowService));
    }

    private void showSettings() {
        if (!PermissionGuard.executeIfPermitted(Permission.SETTINGS_MANAGE, "access settings", () -> {})) return;
        selectNavItem(settingsNav);
        breadcrumbNav.setPath("Admin", "Settings");
        setContent(buildSettingsView());
        enableDetach("settings", "Settings", this::buildSettingsView);
    }

    // ===== AWS Session Helpers (Multi-Account Support) =====

    /**
     * Gets the active AWS session manager from the registry.
     * Falls back to legacy awsSessionManager if no account is selected.
     */
    private AWSSessionManager getActiveSessionManager() {
        AWSSessionManager activeManager = cloudAccountRegistry.getActiveSessionManager();
        return activeManager != null ? activeManager : awsSessionManager;
    }

    /**
     * Checks if there's an active AWS session (from registry or legacy).
     */
    private boolean hasActiveAwsSession() {
        return cloudAccountRegistry.hasActiveSession() || awsSessionManager.hasActiveSession();
    }

    /**
     * True if {@code t} (or anything in its cause chain) is a cancellation or
     * interruption. Used to suppress red "failed" toasts when the user
     * themselves asked for the operation to stop.
     */
    private static boolean isCancellation(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof java.util.concurrent.CancellationException
                    || c instanceof InterruptedException) return true;
        }
        // Defensive: check the message too — some SDK wrappers flatten the
        // cause chain and stash the original in the message only.
        String msg = t != null ? t.getMessage() : null;
        if (msg != null && (msg.contains("CancellationException")
                || (msg.startsWith("Task ") && msg.contains("ScheduledFutureTask")))) {
            return true;
        }
        return false;
    }

    /**
     * Cached per-account AWS client factory. Each factory internally caches
     * {@code Ec2Client} per region, so returning the SAME factory across
     * callers means we share HTTP connection pools, TLS contexts, and the
     * Apache HttpClient thread group — rather than spawning fresh ones for
     * every "Bulk IP" / "IP Renewal" / "DNS" dialog click.
     *
     * <p>Keyed on the active session manager identity so switching accounts
     * produces a fresh factory. Invalidated when the session is torn down
     * via {@link #invalidateAwsClientFactoryCache()}.
     */
    private final java.util.Map<Object, AWSClientFactory> awsClientFactoryCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Returns a (possibly cached) AWS client factory for the active account.
     */
    private AWSClientFactory createActiveClientFactory() {
        AWSSessionManager sm = getActiveSessionManager();
        if (sm == null) return new AWSClientFactory(sm); // will throw, preserves old behavior
        // Using the session manager instance as the cache key. A new account/
        // role selection installs a new SessionManager, which naturally misses
        // the cache and builds a fresh factory.
        return awsClientFactoryCache.computeIfAbsent(sm, key -> new AWSClientFactory(sm));
    }

    /**
     * Drop cached factories — called on logout and when the active account
     * changes so subsequent {@code createActiveClientFactory()} calls build a
     * fresh factory bound to the new account's credentials.
     *
     * <p><b>Important:</b> we do NOT call {@code f.close()} here. Many
     * long-lived services (ElasticIPService, SecondaryIPRenewalService, etc.)
     * captured the previous factory at MainController construction time and
     * may still hold an Ec2Client reference for an in-flight call. Closing
     * those clients here terminates each client's internal
     * {@code ScheduledThreadPoolExecutor} (the SDK's per-client timer pool
     * used for {@code apiCallTimeout}) and the next call from the holder
     * fails with {@code "ScheduledFutureTask … rejected from
     * ScheduledThreadPoolExecutor[Terminated]"}.
     *
     * <p>Letting the unreferenced factories + clients become GC-eligible once
     * their last holder releases them is safe: the SDK's timer threads are
     * daemons (they don't block JVM exit), and the actual HTTP connection
     * pool lives on the static shared HTTP client.
     */
    private void invalidateAwsClientFactoryCache() {
        awsClientFactoryCache.clear();
    }

    /**
     * Shows a warning when no AWS session is active.
     */
    private void showNoSessionWarning(String toolName) {
        DialogUtils.showWarning("AWS Session Required", "No Active AWS Session",
                "Please start an AWS session to use " + toolName + ".");
    }

    // ===== IP Management Dialog Handlers =====

    private void showBulkIPManagement() {
        if (!hasActiveAwsSession()) {
            showNoSessionWarning("IP management tools");
            return;
        }

        try {
            AWSClientFactory clientFactory = createActiveClientFactory();
            BulkIPManagementDialog dialog = new BulkIPManagementDialog(clientFactory);
            dialog.showAndWait();
        } catch (Exception ex) {
            log.error("Error showing Bulk IP Management dialog", ex);
            DialogUtils.showError("Error", "Failed to open Bulk IP Management", ex.getMessage());
        }
    }

    private void showIPCleanup() {
        if (!hasActiveAwsSession()) {
            showNoSessionWarning("IP cleanup tools");
            return;
        }

        try {
            AWSClientFactory clientFactory = createActiveClientFactory();
            IPCleanupDialog dialog = new IPCleanupDialog(clientFactory);
            dialog.showAndWait();
        } catch (Exception ex) {
            log.error("Error showing IP Cleanup dialog", ex);
            DialogUtils.showError("Error", "Failed to open IP Cleanup", ex.getMessage());
        }
    }

    private void showInstanceIPMigration() {
        if (!hasActiveAwsSession()) {
            showNoSessionWarning("IP migration tools");
            return;
        }

        try {
            AWSClientFactory clientFactory = createActiveClientFactory();
            InstanceIPMigrationDialog dialog = new InstanceIPMigrationDialog(clientFactory);
            dialog.showAndWait();
        } catch (Exception ex) {
            log.error("Error showing Instance IP Migration dialog", ex);
            DialogUtils.showError("Error", "Failed to open Instance IP Migration", ex.getMessage());
        }
    }

    private void showPTRManagement() {
        if (!hasActiveAwsSession()) {
            showNoSessionWarning("PTR management tools");
            return;
        }

        try {
            AWSClientFactory clientFactory = createActiveClientFactory();
            PTRManagementDialog dialog = new PTRManagementDialog(clientFactory);
            dialog.showAndWait();
        } catch (Exception ex) {
            log.error("Error showing PTR Management dialog", ex);
            DialogUtils.showError("Error", "Failed to open PTR Management", ex.getMessage());
        }
    }

    private void showBulkInstanceManagement() {
        if (!hasActiveAwsSession()) {
            DialogUtils.showWarning("AWS Session Required", "No Active AWS Session",
                    "Please start an AWS session to use instance management tools.");
            return;
        }

        try {
            AWSClientFactory clientFactory = createActiveClientFactory();
            BulkInstanceManagementDialog dialog = new BulkInstanceManagementDialog(clientFactory);
            dialog.showAndWait();
        } catch (Exception ex) {
            log.error("Error showing Bulk Instance Management dialog", ex);
            DialogUtils.showError("Error", "Failed to open Bulk Instance Management", ex.getMessage());
        }
    }

    private void showSecondaryIPRenewal() {
        if (!hasActiveAwsSession()) {
            DialogUtils.showWarning("AWS Session Required", "No Active AWS Session",
                    "Please start an AWS session to use Secondary IP Renewal.");
            return;
        }

        try {
            AWSClientFactory clientFactory = createActiveClientFactory();
            // Use the rebuilt MVVM wizard (12 files in iprenewal/ package)
            com.agency.mtacontrol.ui.components.iprenewal.NewIPRenewalWizard wizard =
                    new com.agency.mtacontrol.ui.components.iprenewal.NewIPRenewalWizard(clientFactory, vaultService);
            java.util.Optional<Boolean> result = wizard.openWizard();
            if (result.isPresent() && result.get()) {
                log.info("IP Renewal Wizard completed successfully");
            }
        } catch (Exception ex) {
            log.error("Error showing IP Renewal Wizard", ex);
            DialogUtils.showError("Error", "Failed to open IP Renewal Wizard", ex.getMessage());
        }
    }

    /**
     * Show dialog to add secondary private or public IPs to selected instances.
     * Uses AWS instance type limits to determine available slots.
     */
    private void showAddSecondaryIPsDialog(TableView<Server> table, AddSecondaryIPsDialog.Mode mode) {
        if (!hasActiveAwsSession()) {
            DialogUtils.showWarning("AWS Session Required", "No Active AWS Session",
                    "Please start an AWS session to add secondary IPs.");
            return;
        }

        List<Server> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
        if (selected.isEmpty()) {
            ToastNotification.warning("No instances selected");
            return;
        }

        // Filter to only running instances
        List<Server> runningInstances = selected.stream()
                .filter(s -> s.getInstanceState() == Server.Status.RUNNING)
                .collect(java.util.stream.Collectors.toList());

        if (runningInstances.isEmpty()) {
            ToastNotification.warning("No running instances selected. Only running instances can have IPs added.");
            return;
        }

        if (runningInstances.size() < selected.size()) {
            int skipped = selected.size() - runningInstances.size();
            ToastNotification.info("Skipping " + skipped + " non-running instance(s)");
        }

        try {
            AWSClientFactory clientFactory = createActiveClientFactory();
            AddSecondaryIPsDialog dialog = new AddSecondaryIPsDialog(clientFactory, runningInstances, mode);
            dialog.initOwner(root.getScene().getWindow());
            dialog.showAndWait();
        } catch (Exception ex) {
            log.error("Error showing Add Secondary IPs dialog", ex);
            DialogUtils.showError("Error", "Failed to open Add Secondary IPs dialog", ex.getMessage());
        }
    }

    /**
     * Renew secondary IPs for each selected instance as independent background operations.
     */
    private void renewSelectedInstanceIPs(TableView<Server> table) {
        if (!hasActiveAwsSession()) {
            ToastNotification.warning("No active AWS session");
            return;
        }

        List<Server> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
        if (selected.isEmpty()) {
            ToastNotification.warning("No instances selected");
            return;
        }

        long count = selected.size();
        ConfirmationDialog renewDialog = new ConfirmationDialog(
                "Renew IPs for " + count + " instance(s)?",
                "This will release and allocate new Elastic IPs for each selected instance's secondary private IPs.",
                ConfirmationDialog.ConfirmationType.WARNING, "Renew", "Cancel");
        renewDialog.addInfo("Instances are processed sequentially with live progress tracking.");
        renewDialog.addInfo("RDNS/PTR records will NOT be configured. Use the IP Renewal Wizard for full renewal with RDNS.");

        renewDialog.showAndWait().ifPresent(confirmed -> {
            if (!confirmed) return;
            launchPerInstanceRenewalInRunner(selected);
        });
    }

    /**
     * Release secondary IPs for each selected instance as independent background operations.
     */
    private void releaseSelectedInstanceIPs(TableView<Server> table) {
        if (!hasActiveAwsSession()) {
            ToastNotification.warning("No active AWS session");
            return;
        }

        List<Server> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
        if (selected.isEmpty()) {
            ToastNotification.warning("No instances selected");
            return;
        }

        AWSClientFactory factory = createActiveClientFactory();
        com.agency.mtacontrol.ui.components.ElasticIpReleaseConfigDialog dialog =
                new com.agency.mtacontrol.ui.components.ElasticIpReleaseConfigDialog(selected, factory);
        dialog.showAndWait().ifPresent(input -> {
            if (input == null || input.ips == null || input.ips.isEmpty()) return;
            launchConfiguredReleaseInRunner(factory, input);
        });
    }

    private void launchConfiguredReleaseInRunner(AWSClientFactory factory,
            com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation.Input input) {
        com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow workflow =
                new com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow(factory);
        com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation op =
                new com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation(workflow);
        com.agency.mtacontrol.service.operation.view.OperationLaunchSupport
                .launchAndExecute(contentArea, op, input);
    }

    /**
     * Fetch secondary private IPs with their RDNS for selected instances and show in a copyable dialog.
     * Format: privateIP|rdns
     */
    private void copySelectedInstanceIpsWithRdns(TableView<Server> table) {
        if (!hasActiveAwsSession()) {
            ToastNotification.warning("No active AWS session");
            return;
        }

        List<Server> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
        if (selected.isEmpty()) {
            ToastNotification.warning("No instances selected");
            return;
        }

        // Create single dialog that will update content
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Secondary IPs & RDNS");
        dialog.setHeaderText("Loading...");
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        // Loading content
        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setProgress(-1);
        spinner.setPrefSize(50, 50);

        VBox loadingContent = new VBox(16);
        loadingContent.setAlignment(Pos.CENTER);
        loadingContent.setPadding(new Insets(24));
        loadingContent.setPrefWidth(550);
        loadingContent.setPrefHeight(300);
        loadingContent.getChildren().addAll(spinner, new Label("Discovering IPs from " + selected.size() + " instance(s)..."));

        dialog.getDialogPane().setContent(loadingContent);

        // Fetch in background
        backgroundExecutor.submit(() -> {
            try {
                AWSClientFactory clientFactory = createActiveClientFactory();
                SecondaryIPRenewalService service = new SecondaryIPRenewalService(clientFactory);

                List<String> instanceIds = selected.stream()
                        .map(Server::getId)
                        .collect(java.util.stream.Collectors.toList());

                log.info("Fetching secondary IPs for {} instances: {}", instanceIds.size(), instanceIds);
                var discoveryResult = service.discoverSecondaryIPsResult(instanceIds);
                if (!discoveryResult.isOk()) {
                    // Don't render "No Secondary IPs Found" when the call failed —
                    // distinguish network/access errors from genuine empty results.
                    final String errMsg = discoveryResult.errorMessage();
                    final var status = discoveryResult.status();
                    Platform.runLater(() -> {
                        if (status == com.agency.mtacontrol.service.cloud.AwsCallResult.Status.CANCELLED) {
                            dialog.close();
                            return;
                        }
                        dialog.setHeaderText("Couldn't Load Secondary IPs");
                        Label errorLabel = new Label(
                                (status == com.agency.mtacontrol.service.cloud.AwsCallResult.Status.NETWORK_ERROR
                                        ? "Network issue while contacting AWS:\n\n"
                                        : status == com.agency.mtacontrol.service.cloud.AwsCallResult.Status.ACCESS_DENIED
                                                ? "Permission denied:\n\n"
                                                : "AWS error:\n\n")
                                + errMsg
                                + "\n\nRetry from the Secondary IPs button after checking your connection / credentials.");
                        errorLabel.setWrapText(true);
                        errorLabel.setStyle("-fx-font-size: " + (int) AppTheme.FONT_MD + "px; -fx-text-fill: " + AppTheme.DANGER + ";");
                        VBox errorContent = new VBox(errorLabel);
                        errorContent.setPadding(new Insets(24));
                        errorContent.setPrefWidth(500);
                        dialog.getDialogPane().setContent(errorContent);
                    });
                    return;
                }
                var ips = discoveryResult.value();
                log.info("Found {} secondary IPs", ips.size());

                // Build the formatted string: privateIP|rdns
                StringBuilder sb = new StringBuilder();
                int countWithRdns = 0;
                int countTotal = 0;

                for (var ip : ips) {
                    countTotal++;
                    String rawRdns = (ip.hasRdns && ip.currentRdns != null && !ip.currentRdns.isEmpty())
                            ? ip.currentRdns : "(no RDNS)";
                    // Strip trailing dot from DNS FQDN (e.g. "host.example.com." -> "host.example.com")
                    String rdns = rawRdns.endsWith(".") ? rawRdns.substring(0, rawRdns.length() - 1) : rawRdns;
                    if (ip.hasRdns && ip.currentRdns != null && !ip.currentRdns.isEmpty()) {
                        countWithRdns++;
                    }
                    sb.append(ip.privateIp).append("|").append(rdns).append("\n");
                }

                String result = sb.toString().trim();
                int finalCountWithRdns = countWithRdns;
                int finalCountTotal = countTotal;

                Platform.runLater(() -> {
                    if (ips.isEmpty()) {
                        dialog.setHeaderText("No Secondary IPs Found");
                        Label noIpsLabel = new Label("No secondary private IPs found for the selected instances.\n\n" +
                                "Secondary IPs are private IPs beyond the primary IP that can have Elastic IPs attached.");
                        noIpsLabel.setWrapText(true);
                        noIpsLabel.getStyleClass().add("label-form-field");
                        VBox emptyContent = new VBox(noIpsLabel);
                        emptyContent.setPadding(new Insets(24));
                        emptyContent.setPrefWidth(400);
                        dialog.getDialogPane().setContent(emptyContent);
                        return;
                    }

                    dialog.setHeaderText(finalCountTotal + " IPs found (" + finalCountWithRdns + " with RDNS)");

                    VBox content = new VBox(12);
                    content.setPadding(new Insets(16));
                    content.setPrefWidth(550);
                    content.setPrefHeight(400);

                    Label formatLabel = new Label("Format: privateIP|rdns");
                    formatLabel.getStyleClass().add("label-helper");

                    TextArea textArea = new TextArea(result);
                    textArea.setEditable(false);
                    textArea.setStyle("-fx-font-family: 'Monospace'; -fx-font-size: " + (int)AppTheme.FONT_SM + "px; " +
                            "-fx-control-inner-background: #1E1E2E; -fx-text-fill: #CDD6F4;");
                    VBox.setVgrow(textArea, Priority.ALWAYS);

                    // Copy button
                    Button copyBtn = new Button("Copy to Clipboard");
                    FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
                    copyIcon.setIconSize(13);
                    copyIcon.setIconColor(Color.WHITE);
                    copyBtn.setGraphic(copyIcon);
                    copyBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                            "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-padding: 8 18; " +
                            "-fx-background-radius: 6; -fx-cursor: hand;");
                    copyBtn.setOnAction(ev -> {
                        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
                        javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
                        cc.putString(result);
                        clipboard.setContent(cc);
                        ToastNotification.success("Copied " + finalCountTotal + " IPs to clipboard");
                    });

                    HBox btnBox = new HBox(copyBtn);
                    btnBox.setAlignment(Pos.CENTER_RIGHT);

                    content.getChildren().addAll(formatLabel, textArea, btnBox);
                    dialog.getDialogPane().setContent(content);
                });

            } catch (Exception e) {
                log.error("Failed to fetch IPs with RDNS", e);
                Platform.runLater(() -> {
                    dialog.setHeaderText("Error");
                    Label errorLabel = new Label("Failed to fetch IPs: " + e.getMessage());
                    errorLabel.setWrapText(true);
                    errorLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-text-fill: " + AppTheme.DANGER + ";");
                    VBox errorContent = new VBox(errorLabel);
                    errorContent.setPadding(new Insets(24));
                    errorContent.setPrefWidth(400);
                    dialog.getDialogPane().setContent(errorContent);
                });
            }
        });

        dialog.showAndWait();
    }

    private void showSpfDmarcDialog(TableView<Server> table) {
        // Collect public IPs from selected instances (or all if none selected)
        List<Server> servers = table.getSelectionModel().isEmpty() ?
                new ArrayList<>(filteredServers) :
                new ArrayList<>(table.getSelectionModel().getSelectedItems());

        // Collect instance IDs to fetch their Elastic IPs
        List<String> instanceIds = servers.stream()
                .map(Server::getId)
                .filter(id -> id != null && !id.isEmpty())
                .collect(java.util.stream.Collectors.toList());

        List<String> primaryIps = new ArrayList<>();
        for (Server server : servers) {
            if (server.getPrimaryPublicIp() != null && !server.getPrimaryPublicIp().isEmpty()) {
                primaryIps.add(server.getPrimaryPublicIp());
            }
        }

        // describeAddresses is a network round-trip — punt to backgroundExecutor so the
        // FX thread doesn't freeze on slow AWS responses. Dialog opens after the fetch.
        boolean needsAws = hasActiveAwsSession() && !instanceIds.isEmpty();
        if (!needsAws) {
            openSpfDmarcDialogWithIps(primaryIps);
            return;
        }

        Task<List<String>> task = new Task<>() {
            @Override
            protected List<String> call() {
                List<String> all = new ArrayList<>(primaryIps);
                try {
                    AWSClientFactory factory = createActiveClientFactory();
                    try (var ec2 = factory.createEc2Client()) {
                        var addressResponse = ec2.describeAddresses(
                                software.amazon.awssdk.services.ec2.model.DescribeAddressesRequest.builder()
                                        .filters(software.amazon.awssdk.services.ec2.model.Filter.builder()
                                                .name("instance-id")
                                                .values(instanceIds)
                                                .build())
                                        .build()
                        );
                        for (var address : addressResponse.addresses()) {
                            if (address.publicIp() != null && !address.publicIp().isEmpty()) {
                                all.add(address.publicIp());
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("Failed to fetch Elastic IPs for SPF/DMARC: {}", e.getMessage());
                }
                return all.stream().distinct().collect(java.util.stream.Collectors.toList());
            }
        };
        task.setOnSucceeded(e -> openSpfDmarcDialogWithIps(task.getValue()));
        task.setOnFailed(e -> {
            log.error("SPF/DMARC EIP fetch failed", task.getException());
            openSpfDmarcDialogWithIps(primaryIps.stream().distinct().collect(java.util.stream.Collectors.toList()));
        });
        backgroundExecutor.submit(task);
    }

    /**
     * Handle the user's choice in the sync-conflict dialog. Runs the actual
     * force-push or pull-and-reload entirely off the FX thread; only the toast
     * + post-pull reload happens back on FX.
     */
    private void handleSyncConflictAction(com.agency.mtacontrol.service.sync.SyncAwareVaultService.ConflictAction action) {
        ToastNotification.info(action == com.agency.mtacontrol.service.sync.SyncAwareVaultService.ConflictAction.FORCE_PUSH
                ? "Force pushing local changes..." : "Pulling remote changes...");
        CompletableFuture.runAsync(() -> {
            try {
                if (action == com.agency.mtacontrol.service.sync.SyncAwareVaultService.ConflictAction.FORCE_PUSH) {
                    byte[] vaultBytes = vaultService.getEncryptedVaultBytes();
                    byte[] usersBytes = userService.getEncryptedUsersVaultBytes();
                    String un = sessionManager.getCurrentUser() != null
                            ? sessionManager.getCurrentUser().getUsername() : "unknown";
                    s3SyncService.forcePush(vaultBytes, usersBytes, un);
                    Platform.runLater(() -> ToastNotification.success("Force push completed — remote vault updated"));
                } else {
                    // Safety net: before the destructive pull overwrites the local vault
                    // (and any unsaved-yet-locally-saved edits made since the divergence),
                    // snapshot the current encrypted vault to a timestamped backup file.
                    // Mirrors the "conflict copy" pattern used by Standard Notes / Obsidian.
                    java.nio.file.Path backup = backupLocalVaultForConflictRecovery();
                    s3SyncService.pullVault();
                    s3SyncService.pullUsersVault();
                    Platform.runLater(() -> {
                        try {
                            userService.reloadFromDisk();
                        } catch (Exception reloadEx) {
                            log.warn("Reload after pull failed", reloadEx);
                        }
                        if (backup != null) {
                            ToastNotification.success("Remote changes pulled — local vault backed up to "
                                    + backup.getFileName());
                        } else {
                            ToastNotification.success("Remote changes pulled successfully");
                        }
                        refreshCurrentView();
                    });
                }
            } catch (Exception syncEx) {
                log.error("Conflict resolution failed", syncEx);
                Platform.runLater(() -> ToastNotification.error("Sync failed: " + syncEx.getMessage()));
            }
        });
    }

    /**
     * Snapshot the current encrypted vault to a timestamped backup file before
     * the user pulls a remote version that would overwrite local edits. The
     * backup file lives next to the live vault so users can recover by hand
     * (decrypt with their master password, inspect, manually re-apply changes).
     * Returns the backup path on success, null if the snapshot couldn't be taken
     * (still let the pull proceed — better than blocking the conflict resolution).
     */
    private java.nio.file.Path backupLocalVaultForConflictRecovery() {
        try {
            byte[] currentBytes = vaultService.getEncryptedVaultBytes();
            if (currentBytes == null || currentBytes.length == 0) return null;
            java.nio.file.Path vaultPath = vaultService.getVaultPath();
            if (vaultPath == null) return null;
            java.nio.file.Path vaultDir = vaultPath.getParent();
            if (vaultDir == null) return null;
            String ts = java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            java.nio.file.Path backup = vaultDir.resolve("vault.conflict-backup-" + ts + ".enc");
            java.nio.file.Files.write(backup, currentBytes,
                    java.nio.file.StandardOpenOption.CREATE_NEW,
                    java.nio.file.StandardOpenOption.WRITE);
            log.info("Pre-pull conflict backup written to {}", backup);
            return backup;
        } catch (Exception e) {
            log.warn("Failed to write pre-pull vault backup (proceeding with pull anyway)", e);
            return null;
        }
    }

    /** UI-only helper for {@link #showSpfDmarcDialog}; runs on the FX thread. */
    private void openSpfDmarcDialogWithIps(List<String> publicIps) {
        if (publicIps.isEmpty()) {
            DialogUtils.showWarning("No Public IPs", "No Public IPs Found",
                    "No public IP addresses found for the selected instances.\n\nPlease select instances with attached Elastic IPs or public IP addresses.");
            return;
        }
        try {
            SpfDmarcDialog dialog = new SpfDmarcDialog(vaultService, publicIps);
            dialog.setIpAllocations(new ArrayList<>(cachedElasticIps));
            dialog.showAndWait();
        } catch (Exception ex) {
            log.error("Error showing SPF/DMARC dialog", ex);
            DialogUtils.showError("Error", "Failed to open SPF/DMARC Configuration", ex.getMessage());
        }
    }

    /**
     * Show SPF/DMARC Records Viewer dialog with live DNS lookups.
     */
    private void showSpfRecordsViewer(TableView<Server> table) {
        List<Server> servers = new ArrayList<>(filteredServers);
        SpfRecordsViewerDialog dialog = new SpfRecordsViewerDialog(vaultService, servers);
        dialog.showAndWait();
    }

    private void showDkimConfigDialog(TableView<Server> table) {
        log.info("showDkimConfigDialog called");

        // Get selected servers (or all if none selected)
        List<Server> servers = table.getSelectionModel().isEmpty() ?
                new ArrayList<>(filteredServers) :
                new ArrayList<>(table.getSelectionModel().getSelectedItems());

        log.info("DKIM dialog: {} servers selected", servers.size());

        // No hard fail on empty selection: the dialog's in-line picker lets
        // the user pick from the full cached pool. We still warn when even
        // the pool is empty (discovery hasn't completed).
        if (servers.isEmpty() && (cachedServers == null || cachedServers.isEmpty())) {
            DialogUtils.showWarning("No Servers Available", "No Servers Discovered",
                    "Run server discovery first, then re-open this dialog.");
            return;
        }

        try {
            log.info("Creating DkimConfigDialog...");
            List<Server> pool = cachedServers != null ? new ArrayList<>(cachedServers) : new ArrayList<>();
            DkimConfigDialog dialog = new DkimConfigDialog(vaultService, servers, pool);
            log.info("DkimConfigDialog created, showing...");
            dialog.showAndWait().ifPresent(result -> {
                if (result != null && result.isSuccess()) {
                    DialogUtils.showSuccess("DKIM Configuration Complete", "DKIM Keys Generated Successfully",
                            "Keys Generated: " + result.totalKeysGenerated + "\n" +
                            "VMTAs Configured: " + result.totalVmtasConfigured + "\n\n" +
                            "IMPORTANT: Please add the DNS TXT records to your DNS provider.\n" +
                            "The records are shown in the dialog output.");
                }
            });
        } catch (Exception ex) {
            log.error("Error showing DKIM Configuration dialog", ex);
            DialogUtils.showError("Error", "Failed to open DKIM Configuration", "An error occurred: " + ex.getMessage());
        }
    }

    private void showDkimCheckerDialog(TableView<Server> table) {
        List<Server> servers = table.getSelectionModel().isEmpty() ?
                new ArrayList<>(filteredServers) :
                new ArrayList<>(table.getSelectionModel().getSelectedItems());

        if (servers.isEmpty()) {
            DialogUtils.showWarning("No Servers Selected", "No Servers Available",
                    "Please select at least one server to check DKIM status.");
            return;
        }

        try {
            DkimCheckerDialog dialog = new DkimCheckerDialog(vaultService, servers);
            dialog.showAndWait();
        } catch (Exception ex) {
            log.error("Error showing DKIM Checker dialog", ex);
            DialogUtils.showError("Error", "Failed to open DKIM Checker", "An error occurred: " + ex.getMessage());
        }
    }

    /**
     * Show Set PTR dialog for selected EC2 instances.
     * Discovers all Elastic IPs attached to the selected instances and opens
     * the existing SetPtrDialog with group mode for per-instance configuration.
     */
    private void showSetPtrForInstances(TableView<Server> table) {
        if (!hasActiveAwsSession()) {
            showNoSessionWarning("Set PTR");
            return;
        }

        // Get selected servers (or all if none selected)
        List<Server> servers = table.getSelectionModel().isEmpty() ?
                new ArrayList<>(filteredServers) :
                new ArrayList<>(table.getSelectionModel().getSelectedItems());

        if (servers.isEmpty()) {
            DialogUtils.showWarning("No Instances", "No Instances Available",
                    "No EC2 instances found. Please refresh or select instances.");
            return;
        }

        List<String> instanceIds = servers.stream()
                .map(Server::getId)
                .filter(id -> id != null && !id.isEmpty())
                .collect(java.util.stream.Collectors.toList());

        java.util.Map<String, String> instanceNameMap = servers.stream()
                .filter(s -> s.getId() != null)
                .collect(java.util.stream.Collectors.toMap(
                        Server::getId,
                        Server::getDisplayName,
                        (a, b) -> a));

        // Always fetch fresh Elastic IPs for PTR operations — cached allocation IDs
        // may be stale after new IP allocations, causing PTR set failures.
        javafx.scene.control.Alert loadingAlert = new javafx.scene.control.Alert(
                javafx.scene.control.Alert.AlertType.NONE);
        loadingAlert.setTitle("Loading IPs");
        loadingAlert.setHeaderText("Fetching Elastic IPs for selected instances...");
        loadingAlert.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CANCEL);
        loadingAlert.show();

        javafx.concurrent.Task<List<IpAllocation>> fetchTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<IpAllocation> call() {
                List<IpAllocation> result = new ArrayList<>();
                try {
                    AWSClientFactory factory = createActiveClientFactory();
                    try (var ec2 = factory.createEc2Client()) {
                        // Two-pass query for robustness:
                        //   Pass 1: instance-id-filtered describe (cheap, catches the common case).
                        //   Pass 2: unfiltered describe (catches EIPs where AWS doesn't
                        //   return the instance attribution — happens when the EIP is
                        //   associated to a secondary private IP on an ENI). We then
                        //   match by publicIp against the selected servers' known IPs.
                        var addressResponse = ec2.describeAddresses(
                                software.amazon.awssdk.services.ec2.model.DescribeAddressesRequest.builder()
                                        .filters(software.amazon.awssdk.services.ec2.model.Filter.builder()
                                                .name("instance-id")
                                                .values(instanceIds)
                                                .build())
                                        .build()
                        );
                        for (var address : addressResponse.addresses()) {
                            if (address.publicIp() == null || address.publicIp().isEmpty()) continue;
                            IpAllocation alloc = new IpAllocation();
                            alloc.setAllocationId(address.allocationId());
                            alloc.setAssociationId(address.associationId());
                            alloc.setPublicIp(address.publicIp());
                            alloc.setPrivateIp(address.privateIpAddress());
                            alloc.setNetworkInterfaceId(address.networkInterfaceId());
                            if (address.instanceId() != null && !address.instanceId().isBlank()) {
                                alloc.setInstanceId(address.instanceId());
                                alloc.setInstanceName(instanceNameMap.get(address.instanceId()));
                            }
                            result.add(alloc);
                        }

                        // Pass 2: unfiltered describe — covers EIPs the filtered query
                        // missed. Map by publicIp so the matching loop below can
                        // adopt allocation IDs for IPs that didn't show up in pass 1.
                        java.util.Map<String, software.amazon.awssdk.services.ec2.model.Address> allByPublicIp =
                                new java.util.HashMap<>();
                        try {
                            var fullResponse = ec2.describeAddresses(
                                    software.amazon.awssdk.services.ec2.model.DescribeAddressesRequest.builder()
                                            .build());
                            for (var address : fullResponse.addresses()) {
                                if (address.publicIp() != null && !address.publicIp().isEmpty()) {
                                    allByPublicIp.put(address.publicIp(), address);
                                }
                            }
                        } catch (Exception fullEx) {
                            log.warn("Unfiltered EIP query failed (continuing with filtered results): {}",
                                    fullEx.getMessage());
                        }

                        // Adopt EIPs from pass 2 for any server IPs we haven't matched yet.
                        java.util.Set<String> alreadyMatched = result.stream()
                                .map(IpAllocation::getPublicIp)
                                .collect(java.util.stream.Collectors.toSet());
                        for (Server srv : servers) {
                            java.util.List<String> srvIps = new java.util.ArrayList<>();
                            if (srv.getPrimaryPublicIp() != null) srvIps.add(srv.getPrimaryPublicIp());
                            if (srv.getSecondaryIps() != null) {
                                for (IpAllocation s : srv.getSecondaryIps()) {
                                    if (s.getPublicIp() != null) srvIps.add(s.getPublicIp());
                                }
                            }
                            for (String pubIp : srvIps) {
                                if (alreadyMatched.contains(pubIp)) continue;
                                var addr = allByPublicIp.get(pubIp);
                                if (addr == null) continue; // genuinely not an EIP (auto-assign)
                                IpAllocation alloc = new IpAllocation();
                                alloc.setAllocationId(addr.allocationId());
                                alloc.setAssociationId(addr.associationId());
                                alloc.setPublicIp(addr.publicIp());
                                alloc.setPrivateIp(addr.privateIpAddress());
                                alloc.setNetworkInterfaceId(addr.networkInterfaceId());
                                alloc.setInstanceId(srv.getId());
                                alloc.setInstanceName(srv.getDisplayName());
                                result.add(alloc);
                                alreadyMatched.add(pubIp);
                                log.info("Adopted EIP {} for server {} from unfiltered describe (was missed by instance-id filter)",
                                        pubIp, srv.getDisplayName());
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("Failed to fetch Elastic IPs: {}", e.getMessage());
                }
                // Join by PUBLIC IP, not by instance-id. AWS may omit Address.instanceId
                // for EIPs associated to a secondary private IP on a network interface,
                // even though allocationId + publicIp are correctly populated. Using
                // instance-id as the join key would lose those EIPs and the PTR op would
                // fall back to no-allocation placeholders → "Skipping PTR" for every row.
                java.util.Map<String, IpAllocation> byPublicIp = new java.util.HashMap<>();
                for (IpAllocation a : result) {
                    if (a.getPublicIp() != null) byPublicIp.put(a.getPublicIp(), a);
                }
                // Backfill instanceId/instanceName on EIPs that AWS returned without them
                // by matching public IP to whichever server the user selected.
                for (Server server : servers) {
                    if (server.getId() == null) continue;
                    String displayName = server.getDisplayName();
                    String primary = server.getPrimaryPublicIp();
                    if (primary != null && !primary.isBlank()) {
                        IpAllocation eip = byPublicIp.get(primary);
                        if (eip != null) {
                            if (eip.getInstanceId() == null || eip.getInstanceId().isBlank()) {
                                eip.setInstanceId(server.getId());
                                eip.setInstanceName(displayName);
                            }
                        } else {
                            // Server's primary IP is not an EIP — keep the placeholder.
                            IpAllocation alloc = new IpAllocation();
                            alloc.setPublicIp(primary);
                            alloc.setInstanceId(server.getId());
                            alloc.setInstanceName(displayName);
                            result.add(alloc);
                            byPublicIp.put(primary, alloc);
                        }
                    }
                    // Secondary IPs too — each may have its own EIP that PTR needs to set.
                    if (server.getSecondaryIps() != null) {
                        for (IpAllocation secondary : server.getSecondaryIps()) {
                            String secPub = secondary.getPublicIp();
                            if (secPub == null || secPub.isBlank()) continue;
                            IpAllocation eip = byPublicIp.get(secPub);
                            if (eip != null && (eip.getInstanceId() == null || eip.getInstanceId().isBlank())) {
                                eip.setInstanceId(server.getId());
                                eip.setInstanceName(displayName);
                            }
                        }
                    }
                }
                return result;
            }
        };

        fetchTask.setOnSucceeded(event -> {
            loadingAlert.close();
            List<IpAllocation> allIps = fetchTask.getValue();
            if (allIps.isEmpty()) {
                DialogUtils.showWarning("No IPs Found", "No Public IPs Found",
                        "No public IPs found for the selected instances.");
                return;
            }
            // Update cache with fresh allocation data so Elastic IPs pane stays in sync
            for (IpAllocation freshIp : allIps) {
                if (freshIp.getAllocationId() != null) {
                    for (int i = 0; i < cachedElasticIps.size(); i++) {
                        IpAllocation cached = cachedElasticIps.get(i);
                        if (freshIp.getPublicIp() != null && freshIp.getPublicIp().equals(cached.getPublicIp())) {
                            cachedElasticIps.set(i, freshIp);
                            break;
                        }
                    }
                }
            }
            showSetPtrDialog(allIps, () -> log.info("PTR records configured for {} IPs", allIps.size()));
        });

        fetchTask.setOnFailed(event -> {
            loadingAlert.close();
            log.error("Failed to fetch IPs for Set PTR", fetchTask.getException());
            DialogUtils.showWarning("Error", "Failed to Fetch IPs",
                    "Could not retrieve Elastic IPs: " + fetchTask.getException().getMessage());
        });

        // Cancel support
        loadingAlert.setOnCloseRequest(e -> fetchTask.cancel());

        backgroundExecutor.submit(fetchTask);
    }


    /**
     * Enrich IpAllocation objects with existing PTR records from AWS.
     * Filters out default AWS PTR patterns (ec2-*.compute.amazonaws.com).
     */
    private void enrichIpsWithPtrRecords(
            software.amazon.awssdk.services.ec2.Ec2Client ec2,
            List<IpAllocation> allocations) {
        try {
            List<String> allocationIds = allocations.stream()
                    .map(IpAllocation::getAllocationId)
                    .filter(java.util.Objects::nonNull)
                    .collect(java.util.stream.Collectors.toList());

            if (allocationIds.isEmpty()) return;

            var response = ec2.describeAddressesAttribute(
                    software.amazon.awssdk.services.ec2.model.DescribeAddressesAttributeRequest.builder()
                            .allocationIds(allocationIds)
                            .attribute(software.amazon.awssdk.services.ec2.model.AddressAttributeName.DOMAIN_NAME)
                            .build()
            );

            java.util.Map<String, String> ptrMap = new java.util.HashMap<>();
            for (var attr : response.addresses()) {
                if (attr.allocationId() != null && attr.ptrRecord() != null && !attr.ptrRecord().isBlank()) {
                    ptrMap.put(attr.allocationId(), attr.ptrRecord());
                }
            }

            for (IpAllocation alloc : allocations) {
                String ptr = ptrMap.get(alloc.getAllocationId());
                if (ptr != null) {
                    boolean isDefaultAwsPtr = ptr.startsWith("ec2-") && ptr.contains(".compute.amazonaws.com");
                    if (!isDefaultAwsPtr) {
                        alloc.setReverseDnsRecord(ptr);
                        alloc.setReverseDnsConfigured(true);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to enrich IPs with PTR records: {}", e.getMessage());
        }
    }

    private void showBulkSpfDmarcDialog() {
        List<String> instanceIds = cachedServers.stream()
                .map(Server::getId)
                .filter(id -> id != null && !id.isEmpty())
                .collect(java.util.stream.Collectors.toList());

        List<String> primaryIps = new ArrayList<>();
        for (Server server : cachedServers) {
            if (server.getPrimaryPublicIp() != null && !server.getPrimaryPublicIp().isEmpty()) {
                primaryIps.add(server.getPrimaryPublicIp());
            }
        }

        // describeAddresses is a network call — defer to backgroundExecutor.
        boolean needsAws = hasActiveAwsSession() && !instanceIds.isEmpty();
        if (!needsAws) {
            openBulkSpfDmarcDialogWithIps(primaryIps);
            return;
        }

        Task<List<String>> task = new Task<>() {
            @Override
            protected List<String> call() {
                List<String> all = new ArrayList<>(primaryIps);
                try {
                    AWSClientFactory factory = createActiveClientFactory();
                    try (var ec2 = factory.createEc2Client()) {
                        var addressResponse = ec2.describeAddresses(
                                software.amazon.awssdk.services.ec2.model.DescribeAddressesRequest.builder()
                                        .filters(software.amazon.awssdk.services.ec2.model.Filter.builder()
                                                .name("instance-id")
                                                .values(instanceIds)
                                                .build())
                                        .build()
                        );
                        for (var address : addressResponse.addresses()) {
                            if (address.publicIp() != null && !address.publicIp().isEmpty()) {
                                all.add(address.publicIp());
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("Failed to fetch Elastic IPs for bulk SPF/DMARC: {}", e.getMessage());
                }
                return all.stream().distinct().collect(java.util.stream.Collectors.toList());
            }
        };
        task.setOnSucceeded(e -> openBulkSpfDmarcDialogWithIps(task.getValue()));
        task.setOnFailed(e -> {
            log.error("Bulk SPF/DMARC EIP fetch failed", task.getException());
            openBulkSpfDmarcDialogWithIps(primaryIps.stream().distinct().collect(java.util.stream.Collectors.toList()));
        });
        backgroundExecutor.submit(task);
    }

    /** UI-only helper for {@link #showBulkSpfDmarcDialog}; runs on the FX thread. */
    private void openBulkSpfDmarcDialogWithIps(List<String> allPublicIps) {
        if (allPublicIps.isEmpty()) {
            DialogUtils.showWarning("No Public IPs", "No Public IPs Found",
                    "No public IP addresses found across all instances.\n\nPlease ensure instances have Elastic IPs or public IP addresses attached.");
            return;
        }
        try {
            SpfDmarcDialog dialog = new SpfDmarcDialog(vaultService, allPublicIps);
            dialog.setIpAllocations(new ArrayList<>(cachedElasticIps));
            dialog.setTitle("Bulk SPF & DMARC Configuration");
            dialog.setHeaderText("Configure email authentication for ALL " + allPublicIps.size() + " public IPs");
            dialog.showAndWait();
        } catch (Exception ex) {
            log.error("Error showing bulk SPF/DMARC dialog", ex);
            DialogUtils.showError("Error", "Failed to open SPF/DMARC Configuration", ex.getMessage());
        }
    }

    private void showBulkDkimDialog() {
        // Get all running servers for bulk DKIM configuration
        List<Server> runningServers = cachedServers.stream()
                .filter(s -> s.getInstanceState() == Server.Status.RUNNING)
                .collect(java.util.stream.Collectors.toList());

        if (runningServers.isEmpty()) {
            DialogUtils.showWarning("No Running Servers", "No Running Servers Found",
                    "No running servers found for DKIM configuration.\n\nPlease ensure you have running instances with PMTA.");
            return;
        }

        try {
            // Bulk mode: preselect running servers but expose the full cache
            // so the user can still include stopped instances if intended.
            DkimConfigDialog dialog = new DkimConfigDialog(vaultService, runningServers,
                    new ArrayList<>(cachedServers));
            dialog.setTitle("Bulk DKIM Configuration");
            dialog.setHeaderText("Configure DKIM for " + runningServers.size() + " servers");
            dialog.showAndWait();
        } catch (Exception ex) {
            log.error("Error showing bulk DKIM dialog", ex);
            DialogUtils.showError("Error", "Failed to open DKIM Configuration", ex.getMessage());
        }
    }

    // ===== View Builders =====

    private Pane buildDashboardView() {
        VBox view = new VBox(24);
        view.setPadding(new Insets(24));
        view.getStyleClass().add("bg-secondary");

        // Page header
        Label title = new Label("MTA Control Dashboard");
        title.getStyleClass().addAll("page-title", "label-display-sm");

        Label subtitle = new Label("Real-time overview of your email infrastructure");
        subtitle.getStyleClass().add("page-subtitle");

        Label dashboardRefreshLabel = new Label("Last refreshed: " + java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")));
        dashboardRefreshLabel.getStyleClass().add("label-helper");

        // Customize button lets users hide/show dashboard sections.
        Button customizeBtn = new Button("Customize");
        FontIcon customizeIcon = new FontIcon(FontAwesomeSolid.SLIDERS_H);
        customizeIcon.setIconSize(12);
        customizeBtn.setGraphic(customizeIcon);
        customizeBtn.getStyleClass().addAll("button", "button-ghost");
        customizeBtn.setOnAction(e -> {
            com.agency.mtacontrol.ui.components.DashboardCustomizeDialog dlg =
                    new com.agency.mtacontrol.ui.components.DashboardCustomizeDialog(
                            contentArea.getScene() != null ? contentArea.getScene().getWindow() : null);
            dlg.showAndWait();
        });

        VBox titleBox = new VBox(6, title, subtitle, dashboardRefreshLabel);
        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        HBox headerRow = new HBox(AppTheme.SPACING_SM, titleBox, headerSpacer, customizeBtn);
        headerRow.setAlignment(Pos.TOP_LEFT);

        VBox header = new VBox(6, headerRow);
        header.getStyleClass().add("page-header");
        header.setPadding(new Insets(0, 0, 8, 0));

        // ===== Email Performance Section =====
        HBox emailSectionHeader = new HBox(8);
        emailSectionHeader.setAlignment(Pos.CENTER_LEFT);
        FontIcon emailSectionIcon = new FontIcon(FontAwesomeSolid.CHART_LINE);
        emailSectionIcon.setIconSize(14);
        emailSectionIcon.setIconColor(Color.web(AppTheme.textTertiary()));
        Label emailSectionLabel = new Label("EMAIL PERFORMANCE");
        emailSectionLabel.getStyleClass().add("label-field");
        emailSectionLabel.setStyle("-fx-letter-spacing: 0.5;");
        emailSectionHeader.getChildren().addAll(emailSectionIcon, emailSectionLabel);

        FlowPane emailStatsRow = new FlowPane(16, 16);

        deliveryRateCard = new MetricCard("Delivery Rate", FontAwesomeSolid.CHECK_CIRCLE, "\u2014", "Last 24 hours");
        deliveryRateCard.setStatus(MetricCard.Status.NORMAL);
        deliveryRateCard.setTrend(MetricCard.TrendDirection.UP, "+0.3%");
        deliveryRateCard.setCardTooltip("Percentage of emails successfully delivered");
        deliveryRateCard.setOnAction(() -> showPmtaStatus());

        bounceRateCard = new MetricCard("Bounce Rate", FontAwesomeSolid.EXCLAMATION_TRIANGLE, "\u2014", "Last 24 hours");
        bounceRateCard.setStatus(MetricCard.Status.WARNING);
        bounceRateCard.setTrend(MetricCard.TrendDirection.DOWN, "-0.1%");
        bounceRateCard.setCardTooltip("Percentage of bounced emails");
        bounceRateCard.setOnAction(() -> showPmtaStatus());

        queueSizeCard = new MetricCard("Queue Size", FontAwesomeSolid.STREAM, "\u2014", "Pending emails");
        queueSizeCard.setStatus(MetricCard.Status.INFO);
        queueSizeCard.setCardTooltip("Total emails waiting in queue");
        queueSizeCard.setOnAction(() -> showPmtaStatus());

        rblStatusCard = new MetricCard("RBL Status", FontAwesomeSolid.SHIELD_ALT, "\u2014", "All IPs checked");
        rblStatusCard.setStatus(MetricCard.Status.NORMAL);
        rblStatusCard.setCardTooltip("Real-time Blacklist monitoring status");
        rblStatusCard.setOnAction(() -> showEmailHealth());

        emailStatsRow.getChildren().addAll(deliveryRateCard, bounceRateCard, queueSizeCard, rblStatusCard);

        // Add sparklines to email metric cards (sample 24h trend)
        attachSparkline(deliveryRateCard, java.util.List.of(96.5, 97.1, 97.8, 98.2, 98.5, 98.7, 98.5), AppTheme.SUCCESS);
        attachSparkline(bounceRateCard, java.util.List.of(2.1, 1.9, 1.7, 1.5, 1.3, 1.4, 1.2), AppTheme.WARNING);
        attachSparkline(queueSizeCard, java.util.List.of(450.0, 520.0, 480.0, 410.0, 380.0, 320.0, 290.0), AppTheme.PRIMARY);
        attachSparkline(rblStatusCard, java.util.List.of(100.0, 100.0, 100.0, 100.0, 100.0, 100.0, 100.0), AppTheme.SUCCESS);

        // ===== Infrastructure Section =====
        HBox infraSectionHeader = new HBox(8);
        infraSectionHeader.setAlignment(Pos.CENTER_LEFT);
        FontIcon infraSectionIcon = new FontIcon(FontAwesomeSolid.SERVER);
        infraSectionIcon.setIconSize(14);
        infraSectionIcon.setIconColor(Color.web(AppTheme.textTertiary()));
        Label infraSectionLabel = new Label("INFRASTRUCTURE");
        infraSectionLabel.getStyleClass().add("label-field");
        infraSectionLabel.setStyle("-fx-letter-spacing: 0.5;");
        infraSectionHeader.getChildren().addAll(infraSectionIcon, infraSectionLabel);

        FlowPane infraStatsRow = new FlowPane(16, 16);

        long runningInstances = cachedServers.stream()
                .filter(s -> s.getInstanceState() == Server.Status.RUNNING)
                .count();
        String instancesCount = cachedServers.isEmpty() ? "-" : java.text.NumberFormat.getIntegerInstance().format(runningInstances);
        String ipsCount = cachedElasticIps.isEmpty() ? "-" : java.text.NumberFormat.getIntegerInstance().format(cachedElasticIps.size());

        instancesCard = new MetricCard("Active Servers", FontAwesomeSolid.SERVER, instancesCount, "EC2 instances");
        instancesCard.setStatus(MetricCard.Status.NEUTRAL);
        instancesCard.setCardTooltip("Number of running EC2 instances");
        instancesCard.setOnAction(() -> showAwsInstances());

        ipsCard = new MetricCard("Sending IPs", FontAwesomeSolid.NETWORK_WIRED, ipsCount, "Elastic IPs allocated");
        ipsCard.setStatus(MetricCard.Status.NEUTRAL);
        ipsCard.setCardTooltip("Total Elastic IP addresses in use");
        ipsCard.setOnAction(() -> showAwsElasticIps());

        pmtaCard = new MetricCard("PMTA Status", FontAwesomeSolid.ENVELOPE, "\u2014", "All servers");
        pmtaCard.setStatus(MetricCard.Status.NORMAL);
        pmtaCard.setCardTooltip("PowerMTA service status across all servers");
        pmtaCard.setOnAction(() -> showPmtaStatus());

        dnsCard = new MetricCard("DNS Status", FontAwesomeSolid.GLOBE, "\u2014", "PTR/SPF/DKIM");
        dnsCard.setStatus(MetricCard.Status.NORMAL);
        dnsCard.setCardTooltip("DNS record synchronization status");
        dnsCard.setOnAction(() -> showEmailHealth());

        infraStatsRow.getChildren().addAll(instancesCard, ipsCard, pmtaCard, dnsCard);

        // Sparklines on infrastructure cards (sample 7-day trend)
        attachSparkline(instancesCard, java.util.List.of(8.0, 8.0, 9.0, 10.0, 10.0, 11.0, 12.0), AppTheme.PRIMARY);
        attachSparkline(ipsCard, java.util.List.of(24.0, 24.0, 26.0, 28.0, 32.0, 35.0, 38.0), AppTheme.PRIMARY);
        attachSparkline(pmtaCard, java.util.List.of(100.0, 100.0, 99.5, 100.0, 100.0, 99.8, 100.0), AppTheme.SUCCESS);
        attachSparkline(dnsCard, java.util.List.of(98.0, 99.0, 100.0, 99.5, 100.0, 99.8, 100.0), AppTheme.SUCCESS);

        // ===== Quick Actions Card - Using QuickActionButton =====
        VBox quickActionsCard = new VBox(0);
        quickActionsCard.getStyleClass().add("card");

        HBox qaHeader = new HBox(10);
        qaHeader.setAlignment(Pos.CENTER_LEFT);
        qaHeader.setPadding(new Insets(16, 20, 14, 20));
        qaHeader.setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");
        FontIcon qaIcon = new FontIcon(FontAwesomeSolid.BOLT);
        qaIcon.setIconSize(16);
        qaIcon.setIconColor(Color.web(AppTheme.WARNING));
        Label qaTitle = new Label("Quick Actions");
        qaTitle.getStyleClass().add("label-subtitle");
        qaHeader.getChildren().addAll(qaIcon, qaTitle);

        // Quick action buttons using QuickActionButton component
        FlowPane qaRow1 = new FlowPane(16, 12);
        qaRow1.setPadding(new Insets(16, 20, 8, 20));

        QuickActionButton restartPmtaBtn = new QuickActionButton("Restart PMTA", FontAwesomeSolid.REDO, QuickActionButton.Style.DANGER);
        restartPmtaBtn.setOnAction(e -> handleRestartPmta());
        restartPmtaBtn.setTooltipText("Restart PowerMTA service on selected servers");

        QuickActionButton reloadPmtaBtn = new QuickActionButton("Reload Config", FontAwesomeSolid.SYNC, QuickActionButton.Style.PRIMARY);
        reloadPmtaBtn.setOnAction(e -> handleReloadPmtaConfig());
        reloadPmtaBtn.setTooltipText("Reload PMTA configuration without restart");

        QuickActionButton flushQueueBtn = new QuickActionButton("Flush Queues", FontAwesomeSolid.TRASH, QuickActionButton.Style.WARNING);
        flushQueueBtn.setOnAction(e -> handleFlushQueues());
        flushQueueBtn.setTooltipText("Flush all email queues");

        QuickActionButton checkRblBtn = new QuickActionButton("Check RBL", FontAwesomeSolid.SHIELD_ALT, QuickActionButton.Style.SUCCESS);
        checkRblBtn.setOnAction(e -> handleCheckRbl());
        checkRblBtn.setTooltipText("Check all IPs against blacklists");

        qaRow1.getChildren().addAll(restartPmtaBtn, reloadPmtaBtn, flushQueueBtn, checkRblBtn);

        FlowPane qaRow2 = new FlowPane(16, 12);
        qaRow2.setPadding(new Insets(8, 20, 16, 20));

        QuickActionButton renewIpsBtn = new QuickActionButton("Renew IPs", FontAwesomeSolid.EXCHANGE_ALT, QuickActionButton.Style.PRIMARY);
        renewIpsBtn.setOnAction(e -> showSecondaryIPRenewal());
        renewIpsBtn.setTooltipText("Renew secondary Elastic IPs");

        QuickActionButton spfDmarcBtn = new QuickActionButton("SPF/DMARC", FontAwesomeSolid.CERTIFICATE, QuickActionButton.Style.SUCCESS);
        spfDmarcBtn.setOnAction(e -> showBulkSpfDmarcDialog());
        spfDmarcBtn.setTooltipText("Configure SPF and DMARC records");

        QuickActionButton dkimBtn = new QuickActionButton("DKIM Setup", FontAwesomeSolid.KEY, QuickActionButton.Style.WARNING);
        dkimBtn.setOnAction(e -> showBulkDkimDialog());
        dkimBtn.setTooltipText("Configure DKIM signing");

        QuickActionButton healthCheckBtn = new QuickActionButton("Health Check", FontAwesomeSolid.HEARTBEAT, QuickActionButton.Style.SUCCESS);
        healthCheckBtn.setOnAction(e -> handleHealthCheck());
        healthCheckBtn.setTooltipText("Run full infrastructure health check");

        qaRow2.getChildren().addAll(renewIpsBtn, spfDmarcBtn, dkimBtn, healthCheckBtn);

        quickActionsCard.getChildren().addAll(qaHeader, qaRow1, qaRow2);

        // ===== Server Health Overview Card =====
        VBox healthCard = new VBox(0);
        healthCard.getStyleClass().add("card");

        HBox healthHeader = new HBox();
        healthHeader.getStyleClass().add("card-header");
        Label healthTitle = new Label("Server Health Overview");
        healthTitle.getStyleClass().add("card-title");

        Region healthSpacer = new Region();
        HBox.setHgrow(healthSpacer, Priority.ALWAYS);

        Button refreshHealthBtn = new Button("Refresh");
        refreshHealthBtn.getStyleClass().add("button");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(12);
        refreshHealthBtn.setGraphic(refreshIcon);
        refreshHealthBtn.setOnAction(e -> refreshServerHealth());

        healthHeader.getChildren().addAll(healthTitle, healthSpacer, refreshHealthBtn);

        VBox healthContent = new VBox(12);
        healthContent.getStyleClass().add("card-content");

        // Health heatmap — visual grid of all servers colored by status
        dashboardHeatmap = new HealthHeatmap<>();
        dashboardHeatmap.setTitle("Fleet Status");
        refreshDashboardHeatmap();
        dashboardHeatmap.setOnCellClick(s -> showServerHealthDashboard());

        // Sample server health items (will be populated dynamically)
        healthContent.getChildren().addAll(
                dashboardHeatmap,
                buildServerHealthItem("mail-server-01", "Running", 98.5, 1.2, 234),
                buildServerHealthItem("mail-server-02", "Running", 97.8, 1.5, 456),
                buildServerHealthItem("mail-server-03", "Running", 99.1, 0.8, 123),
                buildServerHealthItem("mail-server-04", "Warning", 94.2, 3.8, 1890)
        );

        healthCard.getChildren().addAll(healthHeader, healthContent);

        // ===== Recent Activity Card =====
        VBox activityCard = new VBox(0);
        activityCard.getStyleClass().add("card");

        HBox activityHeader = new HBox();
        activityHeader.getStyleClass().add("card-header");
        Label activityTitle = new Label("Recent Operations");
        activityTitle.getStyleClass().add("card-title");

        Region activitySpacer = new Region();
        HBox.setHgrow(activitySpacer, Priority.ALWAYS);

        Button viewAllBtn = new Button("View All");
        viewAllBtn.getStyleClass().add("button");
        viewAllBtn.setOnAction(e -> showAuditLog());

        activityHeader.getChildren().addAll(activityTitle, activitySpacer, viewAllBtn);

        VBox activityContent = new VBox(8);
        activityContent.getStyleClass().add("card-content");

        // Build timeline of recent operations
        TimelineView activityTimeline = new TimelineView();
        activityTimeline.setPrefHeight(280);
        try {
            var auditLog = OperationAuditLog.getInstance();
            var recentEntries = auditLog.getRecentEntries(8);
            java.util.List<TimelineView.Entry> timelineEntries = new java.util.ArrayList<>();
            for (var entry : recentEntries) {
                boolean success = "SUCCESS".equals(entry.getStatus());
                String opType = entry.getOperationType() != null ? entry.getOperationType() : "Operation";
                int targetCount = (entry.getTargetServers() != null ? entry.getTargetServers().size() : 0) +
                                  (entry.getTargetIps() != null ? entry.getTargetIps().size() : 0);
                String desc = targetCount > 0 ? "On " + targetCount + " target(s)" : entry.getStatus();
                TimelineView.Type type = success ? TimelineView.Type.SUCCESS : TimelineView.Type.ERROR;
                timelineEntries.add(new TimelineView.Entry(opType, desc,
                    entry.getTimestamp() != null ? entry.getTimestamp() : java.time.LocalDateTime.now(), type));
            }
            activityTimeline.setEntries(timelineEntries);
        } catch (Exception e) {
            log.warn("Could not load recent audit entries: {}", e.getMessage());
        }
        activityContent.getChildren().add(activityTimeline);

        activityCard.getChildren().addAll(activityHeader, activityContent);

        // ===== Alerts Card =====
        VBox alertsCard = new VBox(0);
        alertsCard.getStyleClass().add("card");

        HBox alertsHeader = new HBox();
        alertsHeader.getStyleClass().add("card-header");
        Label alertsTitle = new Label("Active Alerts");
        alertsTitle.getStyleClass().add("card-title");

        Region alertsSpacer = new Region();
        HBox.setHgrow(alertsSpacer, Priority.ALWAYS);

        Label alertCount = new Label("0");
        alertCount.setStyle("-fx-background-color: " + AppTheme.SUCCESS_DARK + "; -fx-text-fill: white; -fx-padding: 2 8; -fx-background-radius: 10;");

        alertsHeader.getChildren().addAll(alertsTitle, alertsSpacer, alertCount);

        VBox alertsContent = new VBox(8);
        alertsContent.getStyleClass().add("card-content");
        alertsContent.getChildren().add(new Label("No active alerts"));

        alertsCard.getChildren().addAll(alertsHeader, alertsContent);

        // Layout: Two-column bottom section
        HBox bottomRow = new HBox(16);
        VBox leftColumn = new VBox(16, healthCard, alertsCard);
        VBox rightColumn = new VBox(16, activityCard);
        HBox.setHgrow(leftColumn, Priority.ALWAYS);
        HBox.setHgrow(rightColumn, Priority.ALWAYS);
        leftColumn.setPrefWidth(600);
        rightColumn.setPrefWidth(400);
        bottomRow.getChildren().addAll(leftColumn, rightColumn);

        view.getChildren().addAll(header, emailSectionHeader, emailStatsRow, infraSectionHeader, infraStatsRow, quickActionsCard, bottomRow);

        // Apply user widget-visibility preferences. Tag each section with a
        // stable key so the Customize dialog can hide/show it without layout
        // rebuilds, and re-run whenever the user toggles a preference.
        emailStatsRow.setUserData("widget:email-stats");
        emailSectionHeader.setUserData("widget:email-stats-header");
        infraStatsRow.setUserData("widget:infra-stats");
        infraSectionHeader.setUserData("widget:infra-stats-header");
        quickActionsCard.setUserData("widget:quick-actions");
        bottomRow.setUserData("widget:bottom-row");

        Runnable applyWidgetVisibility = () -> {
            com.agency.mtacontrol.service.UserPreferencesService prefs =
                    com.agency.mtacontrol.service.UserPreferencesService.getInstance();
            if (prefs == null) return;
            boolean showEmail = prefs.isDashboardWidgetVisible("email-stats");
            boolean showInfra = prefs.isDashboardWidgetVisible("infra-stats");
            boolean showActions = prefs.isDashboardWidgetVisible("quick-actions");
            boolean showBottom = prefs.isDashboardWidgetVisible("bottom-row");

            emailSectionHeader.setVisible(showEmail); emailSectionHeader.setManaged(showEmail);
            emailStatsRow.setVisible(showEmail); emailStatsRow.setManaged(showEmail);
            infraSectionHeader.setVisible(showInfra); infraSectionHeader.setManaged(showInfra);
            infraStatsRow.setVisible(showInfra); infraStatsRow.setManaged(showInfra);
            quickActionsCard.setVisible(showActions); quickActionsCard.setManaged(showActions);
            bottomRow.setVisible(showBottom); bottomRow.setManaged(showBottom);
        };
        applyWidgetVisibility.run();
        // UserPreferencesService may not yet be initialized on very first launch
        // before login completes — guard so the dashboard still renders cleanly.
        com.agency.mtacontrol.service.UserPreferencesService prefsSvc =
                com.agency.mtacontrol.service.UserPreferencesService.getInstance();
        if (prefsSvc != null) {
            prefsSvc.addDashboardWidgetListener(applyWidgetVisibility);
        }

        // Staggered entrance animation for dashboard sections (Phase 5.1)
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(60,
            header, emailSectionHeader, emailStatsRow, infraSectionHeader, infraStatsRow, quickActionsCard, bottomRow
        ).play();

        ScrollPane scrollPane = new ScrollPane(view);
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("scroll-pane-transparent");

        StackPane wrapper = new StackPane(scrollPane);
        return wrapper;
    }

    private Button createQuickActionButton(String text, FontAwesomeSolid icon, String color) {
        Button btn = new Button(text);
        btn.getStyleClass().addAll("button", "quick-action-btn");
        btn.setPrefWidth(140);
        btn.setPrefHeight(50);

        FontIcon btnIcon = new FontIcon(icon);
        btnIcon.setIconSize(16);
        btnIcon.setIconColor(Color.web(color));
        btn.setGraphic(btnIcon);
        btn.setContentDisplay(ContentDisplay.TOP);

        return btn;
    }

    // ==================== Professional Toolbar Button Styles ====================

    /**
     * Creates a professional toolbar with grouped buttons and visual separators.
     */
    private HBox createProfessionalToolbar() {
        HBox toolbar = new HBox(8);
        toolbar.getStyleClass().add("action-toolbar");
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(8, 12, 8, 12));
        toolbar.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; " +
                "-fx-border-radius: 8; -fx-background-radius: 8;");
        return toolbar;
    }

    /**
     * Creates a visual separator for toolbar button groups.
     */
    private Region createToolbarSeparator() {
        Region sep = new Region();
        sep.setMinWidth(1);
        sep.setPrefWidth(1);
        sep.setMinHeight(24);
        sep.getStyleClass().add("bg-border-color");
        return sep;
    }

    /**
     * Creates a default styled toolbar button (neutral gray).
     */
    /**
     * Creates a toolbar button styled via CSS classes.
     * @param text Button label
     * @param icon FontAwesome icon
     * @param styleClasses Additional CSS classes (e.g. "button-primary", "button-danger")
     */
    private Button createToolbarButton(String text, FontAwesomeSolid icon, String... styleClasses) {
        Button btn = new Button(text);
        FontIcon btnIcon = new FontIcon(icon);
        btnIcon.setIconSize(13);
        btn.setGraphic(btnIcon);
        btn.getStyleClass().addAll("button", "button-toolbar");
        if (styleClasses.length > 0) {
            btn.getStyleClass().addAll(styleClasses);
        }
        btn.setTooltip(new Tooltip(text));
        return btn;
    }

    /**
     * Creates a toolbar dropdown button using MenuButton for native dropdown behavior.
     */
    private MenuButton createToolbarDropdownButton(String text, FontAwesomeSolid icon, ContextMenu contextMenu, String... styleClasses) {
        MenuButton menuBtn = new MenuButton(text);
        menuBtn.getStyleClass().addAll("button", "button-toolbar");
        if (styleClasses.length > 0) {
            menuBtn.getStyleClass().addAll(styleClasses);
        }

        FontIcon btnIcon = new FontIcon(icon);
        btnIcon.setIconSize(13);
        menuBtn.setGraphic(btnIcon);

        menuBtn.getItems().addAll(contextMenu.getItems());

        return menuBtn;
    }

    private MenuItem createToolbarMenuItem(String text, FontAwesomeSolid icon, javafx.event.EventHandler<javafx.event.ActionEvent> handler) {
        MenuItem item = new MenuItem(text);
        FontIcon menuIcon = new FontIcon(icon);
        menuIcon.setIconSize(14);
        item.setGraphic(menuIcon);
        item.setOnAction(handler);
        return item;
    }

    /**
     * Attach a small sparkline trend chart to the bottom of a metric card.
     * Used on the dashboard to show 24h trend below the metric value.
     */
    // Map of card → its sparkline so we can push live data points later
    private final java.util.Map<MetricCard, SparklineChart> sparklines = new java.util.HashMap<>();

    private void attachSparkline(MetricCard card, java.util.List<Double> values, String color) {
        SparklineChart spark = new SparklineChart(160, 28);
        spark.setLineColor(color);
        spark.setData(values);
        card.getChildren().add(spark);
        sparklines.put(card, spark);
    }

    /**
     * Push a live data point onto a card's sparkline. Older points are dropped
     * to keep the buffer bounded (default 30 points).
     */
    private void pushSparklineSample(MetricCard card, double value) {
        SparklineChart spark = sparklines.get(card);
        if (spark != null) {
            spark.addPoint(value);
        }
    }

    /**
     * Periodically samples live metrics from cachedServers/cachedElasticIps and
     * pushes them onto the dashboard sparklines so they show real trends.
     */
    private void startSparklinePolling() {
        javafx.animation.Timeline poll = new javafx.animation.Timeline(
            new javafx.animation.KeyFrame(javafx.util.Duration.seconds(15), e -> {
                // Skip the whole body when the dashboard isn't on-screen.
                // instancesCard is the canonical "have we built the dashboard"
                // signal, and if it's detached we're wasting 8+ stream pipelines.
                if (instancesCard == null || instancesCard.getScene() == null) return;
                Platform.runLater(() -> {
                    // Active server count → instancesCard
                    long running = cachedServers.stream()
                        .filter(s -> s.getInstanceState() == Server.Status.RUNNING)
                        .count();
                    pushSparklineSample(instancesCard, (double) running);
                    pushSparklineSample(ipsCard, (double) cachedElasticIps.size());

                    // PMTA health: % of servers with HEALTHY health status
                    long total = cachedServers.size();
                    if (total > 0) {
                        long healthy = cachedServers.stream()
                            .filter(s -> s.getHealthStatus() == Server.HealthStatus.HEALTHY)
                            .count();
                        double healthPct = 100.0 * healthy / total;
                        pushSparklineSample(pmtaCard, healthPct);
                        pushSparklineSample(dnsCard, healthPct);
                    }

                    // Operation stats → email KPI proxies until real PMTA counters are wired
                    OperationManager om = OperationManager.getInstance();
                    if (om != null) {
                        long completed = om.getCompletedCount();
                        long failed = om.getFailedCount();
                        long runningOps = om.getRunningCount();
                        long totalOps = completed + failed;
                        ThresholdAlertService alerts = ThresholdAlertService.getInstance();
                        String aggregateId = "aggregate";
                        String aggregateName = "Operations";
                        if (totalOps > 0) {
                            double deliveryRate = 100.0 * completed / totalOps;
                            double bounceRate = 100.0 * failed / totalOps;
                            pushSparklineSample(deliveryRateCard, deliveryRate);
                            pushSparklineSample(bounceRateCard, bounceRate);
                            // Only trigger threshold alerts once we have a
                            // statistically meaningful sample. Firing "50%
                            // bounce rate" off 1-of-2 ops is meaningless —
                            // a single failed retry throws the rate to 33%+
                            // while the user is actively debugging.
                            if (totalOps >= 20) {
                                alerts.recordMetric(aggregateId, aggregateName,
                                        ThresholdAlertService.MetricType.DELIVERY_RATE, deliveryRate);
                                alerts.recordMetric(aggregateId, aggregateName,
                                        ThresholdAlertService.MetricType.BOUNCE_RATE, bounceRate);
                            }
                        }
                        pushSparklineSample(queueSizeCard, (double) runningOps);
                        pushSparklineSample(rblStatusCard, failed == 0 ? 100.0 : 95.0);
                        alerts.recordMetric(aggregateId, aggregateName,
                                ThresholdAlertService.MetricType.QUEUE_SIZE, (double) runningOps);
                    }
                });
            }));
        poll.setCycleCount(javafx.animation.Animation.INDEFINITE);
        poll.play();
    }

    /**
     * Build the "Windows" menu shown in the dashboard header. Lists every
     * currently-open detached window with a click-to-focus action, plus a
     * "Close all windows" entry. Auto-rebuilds when windows open/close.
     */
    private MenuButton buildWindowsMenu() {
        MenuButton menu = new MenuButton();
        FontIcon icon = new FontIcon(FontAwesomeSolid.WINDOW_RESTORE);
        icon.setIconSize(12);
        menu.setGraphic(icon);
        menu.setText("Windows");
        menu.getStyleClass().addAll("button", "button-ghost");
        menu.setTooltip(new Tooltip("Open detached windows"));

        com.agency.mtacontrol.ui.WindowManager wm = com.agency.mtacontrol.ui.WindowManager.getInstance();

        Runnable rebuild = () -> {
            menu.getItems().clear();
            if (wm.getOpenWindows().isEmpty()) {
                MenuItem empty = new MenuItem("No detached windows");
                empty.setDisable(true);
                menu.getItems().add(empty);
                return;
            }
            for (com.agency.mtacontrol.ui.WindowManager.DetachedWindow w : wm.getOpenWindows()) {
                MenuItem item = new MenuItem(w.title);
                FontIcon i = new FontIcon(FontAwesomeSolid.EXTERNAL_LINK_ALT);
                i.setIconSize(11);
                item.setGraphic(i);
                item.setOnAction(e -> wm.focus(w));
                menu.getItems().add(item);
            }
            menu.getItems().add(new SeparatorMenuItem());
            MenuItem closeAll = new MenuItem("Close all detached windows");
            FontIcon closeIcon = new FontIcon(FontAwesomeSolid.TIMES_CIRCLE);
            closeIcon.setIconSize(11);
            closeAll.setGraphic(closeIcon);
            closeAll.setOnAction(e -> wm.closeAll());
            menu.getItems().add(closeAll);
        };

        rebuild.run();
        wm.getOpenWindows().addListener(
                (javafx.collections.ListChangeListener<com.agency.mtacontrol.ui.WindowManager.DetachedWindow>) c -> rebuild.run());
        return menu;
    }

    private void exportInfrastructureReport() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Export Infrastructure Report");
        chooser.setInitialFileName("mta-infrastructure-" + java.time.LocalDate.now() + ".html");
        chooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("HTML Files", "*.html"));
        java.io.File file = chooser.showSaveDialog(
                contentArea.getScene() != null ? contentArea.getScene().getWindow() : null);
        if (file == null) return;

        boolean ok = com.agency.mtacontrol.service.ReportExportService
                .exportInfrastructureReport(file, cachedServers, cachedElasticIps);
        if (ok) {
            ToastNotification.success("Report saved: " + file.getName());
        } else {
            ToastNotification.error("Failed to export report");
        }
    }

    private void exportAuditReport() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Export Audit Report");
        chooser.setInitialFileName("mta-audit-" + java.time.LocalDate.now() + ".html");
        chooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("HTML Files", "*.html"));
        java.io.File file = chooser.showSaveDialog(
                contentArea.getScene() != null ? contentArea.getScene().getWindow() : null);
        if (file == null) return;

        java.time.LocalDateTime to = java.time.LocalDateTime.now();
        java.time.LocalDateTime from = to.minusDays(30);
        boolean ok = com.agency.mtacontrol.service.ReportExportService.exportAuditReport(file, from, to);
        if (ok) {
            ToastNotification.success("Audit report saved: " + file.getName());
        } else {
            ToastNotification.error("Failed to export audit report");
        }
    }

    /**
     * Re-bind the dashboard heatmap to the current cachedServers list. Called
     * after cachedServers is updated (e.g., from refreshServerHealth or
     * account switch) so the visualization always reflects live data.
     */
    private void refreshDashboardHeatmap() {
        if (dashboardHeatmap == null) return;
        // Skip the update when the heatmap isn't currently on-screen — the
        // user navigated away from the dashboard, so recomputing its items
        // every 30 s is wasted CPU + wakes the FX thread for nothing.
        if (dashboardHeatmap.getScene() == null) return;
        dashboardHeatmap.setItems(cachedServers,
            s -> s.getDisplayName() != null ? s.getDisplayName() : (s.getId() != null ? s.getId() : "server"),
            s -> {
                Server.HealthStatus hs = s.getHealthStatus();
                if (hs == Server.HealthStatus.HEALTHY) return HealthHeatmap.Status.HEALTHY;
                if (hs == Server.HealthStatus.NEEDS_ATTENTION) return HealthHeatmap.Status.WARNING;
                if (hs == Server.HealthStatus.CRITICAL) return HealthHeatmap.Status.CRITICAL;
                return HealthHeatmap.Status.UNKNOWN;
            });
    }

    private HBox buildServerHealthItem(String serverName, String status, double deliveryRate,
                                        double bounceRate, int queueSize) {
        HBox item = new HBox(12);
        item.setAlignment(Pos.CENTER_LEFT);
        item.setPadding(new Insets(4, 0, 4, 0));

        // Status indicator
        Region statusDot = new Region();
        statusDot.setMinSize(8, 8);
        statusDot.setMaxSize(8, 8);
        String dotColor = status.equals("Running") ? AppTheme.SUCCESS_DARK :
                          status.equals("Warning") ? AppTheme.WARNING : AppTheme.DANGER;
        statusDot.setStyle("-fx-background-color: " + dotColor + "; -fx-background-radius: 4;");

        // Server name
        Label nameLabel = new Label(serverName);
        nameLabel.setMinWidth(120);
        nameLabel.getStyleClass().add("font-bold");

        // Delivery rate
        VBox deliveryBox = new VBox(2);
        Label deliveryLabel = new Label("Delivery");
        deliveryLabel.getStyleClass().add("label-helper");
        Label deliveryValue = new Label(String.format("%.1f%%", deliveryRate));
        deliveryValue.setStyle("-fx-font-weight: bold; -fx-text-fill: " +
                (deliveryRate >= 95 ? "#1d8102" : deliveryRate >= 90 ? AppTheme.WARNING : AppTheme.DANGER) + ";");
        deliveryBox.getChildren().addAll(deliveryLabel, deliveryValue);

        // Bounce rate
        VBox bounceBox = new VBox(2);
        Label bounceLabel = new Label("Bounce");
        bounceLabel.getStyleClass().add("label-helper");
        Label bounceValue = new Label(String.format("%.1f%%", bounceRate));
        bounceValue.setStyle("-fx-font-weight: bold; -fx-text-fill: " +
                (bounceRate <= 2 ? "#1d8102" : bounceRate <= 5 ? AppTheme.WARNING : AppTheme.DANGER) + ";");
        bounceBox.getChildren().addAll(bounceLabel, bounceValue);

        // Queue size
        VBox queueBox = new VBox(2);
        Label queueLabel = new Label("Queue");
        queueLabel.getStyleClass().add("label-helper");
        Label queueValue = new Label(String.format("%,d", queueSize));
        queueValue.setStyle("-fx-font-weight: bold; -fx-text-fill: " +
                (queueSize < 1000 ? "#1d8102" : queueSize < 5000 ? AppTheme.WARNING : AppTheme.DANGER) + ";");
        queueBox.getChildren().addAll(queueLabel, queueValue);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        item.getChildren().addAll(statusDot, nameLabel, spacer, deliveryBox, bounceBox, queueBox);
        return item;
    }

    private String formatTimeAgo(java.time.LocalDateTime timestamp) {
        if (timestamp == null) return "";
        java.time.Duration duration = java.time.Duration.between(timestamp, java.time.LocalDateTime.now());
        long minutes = duration.toMinutes();
        if (minutes < 1) return "Just now";
        if (minutes < 60) return minutes + " min ago";
        long hours = duration.toHours();
        if (hours < 24) return hours + " hour" + (hours > 1 ? "s" : "") + " ago";
        long days = duration.toDays();
        return days + " day" + (days > 1 ? "s" : "") + " ago";
    }

    // ===== Helpers =====

    /**
     * Combine all servers from AWS, Azure, and Manual sources into a single list.
     */
    private List<Server> getAllCombinedServers() {
        List<Server> all = new java.util.ArrayList<>();
        all.addAll(cachedAwsServers);
        all.addAll(cachedAzureVms);
        all.addAll(cachedManualServers);
        if (all.isEmpty()) {
            all.addAll(cachedServers);
        }
        // Also add vault manual servers if not already included
        Vault vault = vaultService.getCurrentVault();
        if (vault != null) {
            for (Server s : vault.getManualServers()) {
                boolean exists = all.stream().anyMatch(a ->
                        s.getId() != null && s.getId().equals(a.getId()));
                if (!exists) all.add(s);
            }
        }
        return all;
    }

    // ===== Quick Action Handlers =====

    private void handleRestartPmta() {
        ToastNotification.info("Use Bulk Operations to restart PMTA on all servers");
        showBulkOperations();
    }

    private void handleReloadPmtaConfig() {
        ToastNotification.info("Use Bulk Operations to reload PMTA config on all servers");
        showBulkOperations();
    }

    private void handleFlushQueues() {
        ToastNotification.info("Queue management coming soon");
    }

    private void handleCheckRbl() {
        ToastNotification.info("Use Email Health view for RBL checks");
        showEmailHealth();
    }

    private void handleHealthCheck() {
        ToastNotification.info("Running health check on all servers...");
        refreshServerHealth();
    }

    private void refreshServerHealth() {
        refreshDashboardHeatmap();
        ToastNotification.success("Server health data refreshed");
    }

    private VBox buildStatCard(String value, String label, FontAwesomeSolid icon, String color) {
        VBox card = new VBox(8);
        card.getStyleClass().add("stat-card");
        card.setAlignment(Pos.CENTER_LEFT);

        FontIcon iconNode = new FontIcon(icon);
        iconNode.setIconSize(24);
        iconNode.setIconColor(Color.web(color));

        Label valueLabel = new Label(value);
        valueLabel.getStyleClass().add("stat-value");

        Label labelText = new Label(label);
        labelText.getStyleClass().add("stat-label");

        card.getChildren().addAll(iconNode, valueLabel, labelText);

        return card;
    }

    /**
     * Builds a stat card with a placeholder value (for dynamic updates).
     */
    private VBox buildStatCardWithLabel(String label, FontAwesomeSolid icon, String color) {
        VBox card = new VBox(8);
        card.getStyleClass().add("stat-card");
        card.setAlignment(Pos.CENTER_LEFT);

        FontIcon iconNode = new FontIcon(icon);
        iconNode.setIconSize(24);
        iconNode.setIconColor(Color.web(color));

        Label valueLabel = new Label("-");
        valueLabel.getStyleClass().add("stat-value");

        Label labelText = new Label(label);
        labelText.getStyleClass().add("stat-label");

        card.getChildren().addAll(iconNode, valueLabel, labelText);

        return card;
    }

    private HBox buildActivityItem(String text, String time, boolean success) {
        HBox item = new HBox(8);
        item.setAlignment(Pos.CENTER_LEFT);

        Region dot = new Region();
        dot.getStyleClass().addAll("status-dot", success ? "green" : "red");

        Label textLabel = new Label(text);
        textLabel.getStyleClass().add("label-body");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label timeLabel = new Label(time);
        timeLabel.getStyleClass().add("label-caption");

        item.getChildren().addAll(dot, textLabel, spacer, timeLabel);

        return item;
    }

    // ===== MTA-Specific Views =====


    private Pane buildEmailHealthView() {
        VBox view = new VBox(16);
        view.setPadding(new Insets(0));

        // Header
        Label title = new Label("Email Health");
        title.getStyleClass().add("page-title");

        Label subtitle = new Label("Monitor delivery rates, bounces, and blacklist status");
        subtitle.getStyleClass().add("page-subtitle");

        VBox header = new VBox(4, title, subtitle);
        header.getStyleClass().add("page-header");

        // Stats row
        HBox statsRow = new HBox(16);
        VBox overallDelivery = buildStatCard("97.8%", "Avg Delivery Rate", FontAwesomeSolid.CHECK_CIRCLE, "#1d8102");
        VBox overallBounce = buildStatCard("1.8%", "Avg Bounce Rate", FontAwesomeSolid.EXCLAMATION_TRIANGLE, AppTheme.WARNING);
        VBox blacklistedIps = buildStatCard("0", "Blacklisted IPs", FontAwesomeSolid.BAN, "#1d8102");
        VBox cleanIps = buildStatCard(String.valueOf(cachedElasticIps.size()), "Clean IPs", FontAwesomeSolid.SHIELD_ALT, "#1d8102");
        statsRow.getChildren().addAll(overallDelivery, overallBounce, blacklistedIps, cleanIps);

        // Action bar
        HBox actionBar = new HBox(12);
        actionBar.setAlignment(Pos.CENTER_LEFT);

        Button checkRblBtn = new Button("Check All RBLs");
        checkRblBtn.getStyleClass().addAll("button", "button-primary");
        FontIcon rblIcon = new FontIcon(FontAwesomeSolid.SHIELD_ALT);
        rblIcon.setIconSize(12);
        rblIcon.setIconColor(Color.WHITE);
        checkRblBtn.setGraphic(rblIcon);

        Button exportBtn = new Button("Export Report");
        exportBtn.getStyleClass().add("button");
        FontIcon exportIcon = new FontIcon(FontAwesomeSolid.FILE_EXPORT);
        exportIcon.setIconSize(12);
        exportBtn.setGraphic(exportIcon);

        actionBar.getChildren().addAll(checkRblBtn, exportBtn);

        // RBL Status Table
        VBox rblCard = new VBox(0);
        rblCard.getStyleClass().add("card");

        HBox rblHeader = new HBox();
        rblHeader.getStyleClass().add("card-header");
        Label rblTitle = new Label("RBL Check Results");
        rblTitle.getStyleClass().add("card-title");
        rblHeader.getChildren().add(rblTitle);

        TableView<RblCheckEntry> rblTable = new TableView<>();
        rblTable.setPlaceholder(EmptyState.emptyTable("RBL results").compact());

        TableColumn<RblCheckEntry, String> ipCol = new TableColumn<>("IP Address");
        ipCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().ipAddress));
        ipCol.setPrefWidth(150);

        TableColumn<RblCheckEntry, String> rblStatusCol = new TableColumn<>("Status");
        rblStatusCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().status));
        rblStatusCol.setPrefWidth(100);
        rblStatusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item);
                    String color = item.equals("Clean") ? "#1d8102" : AppTheme.DANGER;
                    setStyle("-fx-text-fill: " + color + "; -fx-font-weight: bold;");
                }
            }
        });

        TableColumn<RblCheckEntry, String> blacklistsCol = new TableColumn<>("Blacklists");
        blacklistsCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().blacklists));
        blacklistsCol.setPrefWidth(250);

        TableColumn<RblCheckEntry, String> lastCheckedCol = new TableColumn<>("Last Checked");
        lastCheckedCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().lastChecked));
        lastCheckedCol.setPrefWidth(150);

        rblTable.getColumns().addAll(ipCol, rblStatusCol, blacklistsCol, lastCheckedCol);
        rblTable.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        VBox rblContent = new VBox(rblTable);
        rblContent.getStyleClass().add("card-content");
        VBox.setVgrow(rblTable, Priority.ALWAYS);

        rblCard.getChildren().addAll(rblHeader, rblContent);
        VBox.setVgrow(rblCard, Priority.ALWAYS);

        view.getChildren().addAll(header, statsRow, actionBar, rblCard);
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(60, header, statsRow, actionBar, rblCard).play();

        ScrollPane scrollPane = new ScrollPane(view);
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("scroll-pane-transparent");

        return new StackPane(scrollPane);
    }

    // Helper class for RBL check table
    private static class RblCheckEntry {
        final String ipAddress, status, blacklists, lastChecked;
        RblCheckEntry(String ipAddress, String status, String blacklists, String lastChecked) {
            this.ipAddress = ipAddress;
            this.status = status;
            this.blacklists = blacklists;
            this.lastChecked = lastChecked;
        }
    }

    private Pane buildQueueMonitorView() {
        VBox view = new VBox(16);
        view.setPadding(new Insets(0));

        // Header
        Label title = new Label("Queue Monitor");
        title.getStyleClass().add("page-title");

        Label subtitle = new Label("Monitor and manage email queues across all servers");
        subtitle.getStyleClass().add("page-subtitle");

        VBox header = new VBox(4, title, subtitle);
        header.getStyleClass().add("page-header");

        // Stats row
        HBox statsRow = new HBox(16);
        VBox totalQueue = buildStatCard("12,345", "Total in Queue", FontAwesomeSolid.STREAM, "#0073bb");
        VBox pendingQueue = buildStatCard("10,234", "Pending", FontAwesomeSolid.CLOCK, AppTheme.WARNING);
        VBox deferredQueue = buildStatCard("1,567", "Deferred", FontAwesomeSolid.PAUSE_CIRCLE, AppTheme.WARNING);
        VBox failedQueue = buildStatCard("544", "Failed", FontAwesomeSolid.TIMES_CIRCLE, AppTheme.DANGER);
        statsRow.getChildren().addAll(totalQueue, pendingQueue, deferredQueue, failedQueue);

        // Action bar
        HBox actionBar = new HBox(12);
        actionBar.setAlignment(Pos.CENTER_LEFT);

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().addAll("button", "button-primary");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(12);
        refreshIcon.setIconColor(Color.WHITE);
        refreshBtn.setGraphic(refreshIcon);

        Button flushAllBtn = new Button("Flush All Queues");
        flushAllBtn.getStyleClass().addAll("button", "button-warning");
        FontIcon flushIcon = new FontIcon(FontAwesomeSolid.TRASH);
        flushIcon.setIconSize(12);
        flushAllBtn.setGraphic(flushIcon);

        Button retryFailedBtn = new Button("Retry Failed");
        retryFailedBtn.getStyleClass().add("button");
        FontIcon retryIcon = new FontIcon(FontAwesomeSolid.REDO);
        retryIcon.setIconSize(12);
        retryFailedBtn.setGraphic(retryIcon);

        actionBar.getChildren().addAll(refreshBtn, flushAllBtn, retryFailedBtn);

        // Queue table by server
        TableView<QueueEntry> table = new TableView<>();
        table.setPlaceholder(EmptyState.emptyTable("queue data").compact());

        TableColumn<QueueEntry, String> serverCol = new TableColumn<>("Server");
        serverCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().serverName));
        serverCol.setPrefWidth(180);

        TableColumn<QueueEntry, String> pendingCol = new TableColumn<>("Pending");
        pendingCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().pending));
        pendingCol.setPrefWidth(100);

        TableColumn<QueueEntry, String> deferredCol = new TableColumn<>("Deferred");
        deferredCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().deferred));
        deferredCol.setPrefWidth(100);

        TableColumn<QueueEntry, String> failedCol = new TableColumn<>("Failed");
        failedCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().failed));
        failedCol.setPrefWidth(100);

        TableColumn<QueueEntry, String> rateCol = new TableColumn<>("Send Rate/hr");
        rateCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().sendRate));
        rateCol.setPrefWidth(120);

        table.getColumns().addAll(serverCol, pendingCol, deferredCol, failedCol, rateCol);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        // Sample data
        table.getItems().addAll(
                new QueueEntry("mail-server-01", "2,345", "456", "123", "45,000"),
                new QueueEntry("mail-server-02", "3,456", "567", "234", "52,000"),
                new QueueEntry("mail-server-03", "2,789", "345", "98", "48,000"),
                new QueueEntry("mail-server-04", "1,644", "199", "89", "35,000")
        );

        VBox.setVgrow(table, Priority.ALWAYS);
        view.getChildren().addAll(header, statsRow, actionBar, table);

        // Staggered fade-in for sections
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(60, header, statsRow, actionBar, table).play();

        ScrollPane scrollPane = new ScrollPane(view);
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("scroll-pane-transparent");

        return new StackPane(scrollPane);
    }

    // Helper class for queue table
    private static class QueueEntry {
        final String serverName, pending, deferred, failed, sendRate;
        QueueEntry(String serverName, String pending, String deferred, String failed, String sendRate) {
            this.serverName = serverName;
            this.pending = pending;
            this.deferred = deferred;
            this.failed = failed;
            this.sendRate = sendRate;
        }
    }

    private Pane buildAuditLogView() {
        // Use the new H2-backed AuditTrailPane with filtering, search, and CSV export
        if (cachedAuditTrailPane == null) {
            cachedAuditTrailPane = new AuditTrailPane();
        }
        VBox.setVgrow(cachedAuditTrailPane, Priority.ALWAYS);
        StackPane wrapper = new StackPane(cachedAuditTrailPane);
        VBox.setVgrow(wrapper, Priority.ALWAYS);
        return wrapper;
    }

    // Helper class for audit log table
    private static class AuditLogEntry {
        final String timestamp, user, operation, targets, status, duration;
        AuditLogEntry(String timestamp, String user, String operation, String targets, String status, String duration) {
            this.timestamp = timestamp;
            this.user = user;
            this.operation = operation;
            this.targets = targets;
            this.status = status;
            this.duration = duration;
        }
    }

    private Pane buildAwsInstancesView() {
        VBox view = new VBox(12);

        Label title = new Label("EC2 Instances");
        title.getStyleClass().add("page-title");

        Label countLabel = new Label("(" + cachedServers.size() + ")");
        countLabel.getStyleClass().add("page-count");

        Label filteredLabel = new Label();
        filteredLabel.getStyleClass().add("label-body");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(filteredLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.TERTIARY);
        filteredLabel.setVisible(false);
        filteredLabel.setManaged(false);

        Label ec2RefreshLabel = new Label();
        ec2RefreshLabel.getStyleClass().add("label-helper");

        // Inline metric chips for fleet stats (running/stopped/total)
        MetricChip runningChip = new MetricChip("Running", FontAwesomeSolid.PLAY)
            .withStatus(MetricChip.Status.SUCCESS);
        MetricChip stoppedChip = new MetricChip("Stopped", FontAwesomeSolid.STOP)
            .withStatus(MetricChip.Status.DEFAULT);
        MetricChip pendingChip = new MetricChip("Pending", FontAwesomeSolid.CLOCK)
            .withStatus(MetricChip.Status.WARNING);
        Runnable refreshChips = () -> {
            long running = cachedServers.stream().filter(s -> s.getInstanceState() == Server.Status.RUNNING).count();
            long stopped = cachedServers.stream().filter(s -> s.getInstanceState() == Server.Status.STOPPED).count();
            long pending = cachedServers.stream().filter(s -> s.getInstanceState() == Server.Status.PENDING).count();
            runningChip.setValue(running);
            stoppedChip.setValue(stopped);
            pendingChip.setValue(pending);
        };
        refreshChips.run();
        cachedServers.addListener((javafx.collections.ListChangeListener<Server>) c -> refreshChips.run());

        HBox chipsBar = new HBox(8, runningChip, stoppedChip, pendingChip);
        chipsBar.setAlignment(Pos.CENTER_LEFT);
        chipsBar.setPadding(new Insets(0, 0, 4, 0));

        HBox titleBox = new HBox(8, title, countLabel, filteredLabel, ec2RefreshLabel);
        titleBox.setAlignment(Pos.CENTER_LEFT);

        // Status message for when no session
        Label statusLabel = new Label();
        statusLabel.setWrapText(true);
        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.WARNING);
        statusLabel.setVisible(false);
        statusLabel.setManaged(false);

        // Search/Filter bar (AWS-style)
        SearchFilterBar<Server> searchBar = new SearchFilterBar<>();
        searchBar.addFilterAttribute("Name", s -> s.getLabel() != null ? s.getLabel() : "");
        searchBar.addFilterAttribute("Instance ID", Server::getId);
        searchBar.addFilterAttribute("Instance state", s -> s.getInstanceState() != null ? s.getInstanceState().name().toLowerCase() : "");
        searchBar.addFilterAttribute("Instance type", s -> s.getInstanceType() != null ? s.getInstanceType() : "");
        searchBar.addFilterAttribute("Availability Zone", s -> s.getAvailabilityZone() != null ? s.getAvailabilityZone() : "");
        searchBar.addFilterAttribute("Public IPv4", s -> s.getPrimaryPublicIp() != null ? s.getPrimaryPublicIp() : "");
        searchBar.addFilterAttribute("Private IPv4", s -> s.getPrimaryPrivateIp() != null ? s.getPrimaryPrivateIp() : "");

        // Set all-attributes matcher to search all fields
        searchBar.setAllAttributesMatcher((server, searchText) -> {
            String search = searchText.toLowerCase();
            return (server.getLabel() != null && server.getLabel().toLowerCase().contains(search)) ||
                   (server.getId() != null && server.getId().toLowerCase().contains(search)) ||
                   (server.getInstanceState() != null && server.getInstanceState().name().toLowerCase().contains(search)) ||
                   (server.getInstanceType() != null && server.getInstanceType().toLowerCase().contains(search)) ||
                   (server.getAvailabilityZone() != null && server.getAvailabilityZone().toLowerCase().contains(search)) ||
                   (server.getPrimaryPublicIp() != null && server.getPrimaryPublicIp().toLowerCase().contains(search)) ||
                   (server.getPrimaryPrivateIp() != null && server.getPrimaryPrivateIp().toLowerCase().contains(search));
        });

        // Initialize filtered list with all items
        filteredServers.setAll(cachedServers);
        searchBar.setItems(cachedServers, filteredServers);

        // Update filtered count label
        filteredServers.addListener((javafx.collections.ListChangeListener<Server>) c -> {
            if (filteredServers.size() < cachedServers.size()) {
                filteredLabel.setText("showing " + filteredServers.size() + " of " + cachedServers.size());
                filteredLabel.setVisible(true);
                filteredLabel.setManaged(true);
            } else {
                filteredLabel.setVisible(false);
                filteredLabel.setManaged(false);
            }
        });

        // Instances table - now uses filtered list
        TableView<Server> table = new TableView<>();
        table.setItems(filteredServers);

        // Apply professional table styling
        TableViewStyler.applyProfessionalStyle(table);
        table.setPlaceholder(EmptyState.noSearchResults().compact());
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        // Professional Action Toolbar
        HBox actionBar = createProfessionalToolbar();

        // Refresh button
        Button refreshBtn = createToolbarButton("Refresh", FontAwesomeSolid.SYNC);

        // Separator between refresh and instance actions
        Region tbSep1 = createToolbarSeparator();

        // Instance control buttons
        Button startBtn = createToolbarButton("Start", FontAwesomeSolid.PLAY, "button-success");
        startBtn.setDisable(true);

        Button stopBtn = createToolbarButton("Stop", FontAwesomeSolid.STOP, "button-danger");
        stopBtn.setDisable(true);

        Button rebootBtn = createToolbarButton("Reboot", FontAwesomeSolid.REDO, "button-warning");
        rebootBtn.setDisable(true);

        // Separator between instance actions and details
        Region tbSep2 = createToolbarSeparator();

        Button showDetailsBtn = createToolbarButton("Details", FontAwesomeSolid.INFO_CIRCLE);
        showDetailsBtn.setDisable(true);

        // Separator between details and IP operations
        Region tbSep3 = createToolbarSeparator();

        // IP Management dropdown
        ContextMenu ipContextMenu = new ContextMenu();
        ipContextMenu.getItems().addAll(
                createToolbarMenuItem("Add Private IPs", FontAwesomeSolid.PLUS_CIRCLE,
                        e -> showAddSecondaryIPsDialog(table, AddSecondaryIPsDialog.Mode.ADD_PRIVATE_IPS)),
                createToolbarMenuItem("Add Public IPs", FontAwesomeSolid.GLOBE,
                        e -> showAddSecondaryIPsDialog(table, AddSecondaryIPsDialog.Mode.ADD_PUBLIC_IPS)),
                new SeparatorMenuItem(),
                createToolbarMenuItem("IP Wizard", FontAwesomeSolid.MAGIC,
                        e -> showSecondaryIPRenewal()),
                createToolbarMenuItem("Renew IPs", FontAwesomeSolid.SYNC,
                        e -> renewSelectedInstanceIPs(table)),
                new SeparatorMenuItem(),
                createToolbarMenuItem("Release IPs", FontAwesomeSolid.TRASH_ALT,
                        e -> releaseSelectedInstanceIPs(table)),
                createToolbarMenuItem("Copy IPs & rDNS", FontAwesomeSolid.CLIPBOARD_LIST,
                        e -> copySelectedInstanceIpsWithRdns(table))
        );
        MenuButton ipManagementMenu = createToolbarDropdownButton("IP Management", FontAwesomeSolid.NETWORK_WIRED, ipContextMenu);

        // DNS & Email dropdown
        ContextMenu dnsContextMenu = new ContextMenu();
        dnsContextMenu.getItems().addAll(
                createToolbarMenuItem("SPF/DMARC Setup", FontAwesomeSolid.SHIELD_ALT,
                        e -> showSpfDmarcDialog(table)),
                createToolbarMenuItem("View SPF Records", FontAwesomeSolid.EYE,
                        e -> showSpfRecordsViewer(table)),
                new SeparatorMenuItem(),
                createToolbarMenuItem("DKIM Configuration", FontAwesomeSolid.KEY,
                        e -> showDkimConfigDialog(table)),
                createToolbarMenuItem("DKIM Checker", FontAwesomeSolid.CHECK_CIRCLE,
                        e -> showDkimCheckerDialog(table)),
                new SeparatorMenuItem(),
                createToolbarMenuItem("Set PTR", FontAwesomeSolid.EXCHANGE_ALT,
                        e -> showSetPtrForInstances(table))
        );
        MenuButton dnsEmailMenu = createToolbarDropdownButton("DNS & Email", FontAwesomeSolid.MAIL_BULK, dnsContextMenu);

        // Export button
        Region tbSep4 = createToolbarSeparator();
        Button exportBtn = createToolbarButton("Export", FontAwesomeSolid.FILE_EXPORT);
        exportBtn.setOnAction(e -> exportTableToCsv(filteredServers, "ec2-instances"));

        // Column visibility toggle
        MenuButton columnsBtn = new MenuButton("Columns");
        FontIcon columnsIcon = new FontIcon(FontAwesomeSolid.COLUMNS);
        columnsIcon.setIconSize(14);
        columnsBtn.setGraphic(columnsIcon);
        columnsBtn.getStyleClass().addAll("button", "button-toolbar");

        // Spacer to push launch to the right
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Launch Instances button (accent - stands out)
        Button launchBtn = createToolbarButton("Launch Instances", FontAwesomeSolid.ROCKET, "button-accent");

        // Bulk provisioning wizard button — multi-batch launches
        Button bulkLaunchBtn = createToolbarButton("Bulk Provision", FontAwesomeSolid.LAYER_GROUP, "button-ghost");
        bulkLaunchBtn.setOnAction(e -> {
            if (!hasActiveAwsSession()) {
                showNoSessionWarning("Bulk Provision");
                return;
            }
            com.agency.mtacontrol.ui.components.BulkServerProvisioningWizard wz =
                    new com.agency.mtacontrol.ui.components.BulkServerProvisioningWizard(this::createActiveClientFactory);
            wz.showAndWait();
        });

        // Terminate button
        Button terminateBtn = createToolbarButton("Terminate", FontAwesomeSolid.TRASH_ALT, "button-danger");
        terminateBtn.setDisable(true);

        actionBar.getChildren().addAll(
                refreshBtn, tbSep1,
                startBtn, stopBtn, rebootBtn, tbSep2,
                showDetailsBtn, tbSep3,
                ipManagementMenu, dnsEmailMenu, tbSep4, exportBtn, columnsBtn,
                spacer, terminateBtn, bulkLaunchBtn, launchBtn);

        // Enable/disable buttons based on selection
        table.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            boolean hasSelection = !table.getSelectionModel().isEmpty();
            boolean hasSession = hasActiveAwsSession();
            int selectionCount = table.getSelectionModel().getSelectedItems().size();

            // Show Details enabled only when exactly 1 instance selected
            showDetailsBtn.setDisable(selectionCount != 1);

            terminateBtn.setDisable(!hasSelection || !hasSession);

            if (hasSelection && hasSession) {
                List<Server> selectedItems = new ArrayList<>(table.getSelectionModel().getSelectedItems());

                // Start enabled if ANY selected instance is stopped
                boolean anyStopped = selectedItems.stream()
                        .anyMatch(s -> s.getInstanceState() == Server.Status.STOPPED);
                startBtn.setDisable(!anyStopped);

                // Stop enabled if ANY selected instance is running
                boolean anyRunning = selectedItems.stream()
                        .anyMatch(s -> s.getInstanceState() == Server.Status.RUNNING);
                stopBtn.setDisable(!anyRunning);

                // Reboot enabled if ANY selected instance is running
                rebootBtn.setDisable(!anyRunning);
            } else {
                startBtn.setDisable(true);
                stopBtn.setDisable(true);
                rebootBtn.setDisable(true);
            }
        });

        // Checkbox column with Select All header
        TableColumn<Server, Boolean> checkCol = new TableColumn<>();
        checkCol.setPrefWidth(40);
        checkCol.setMinWidth(40);
        checkCol.setMaxWidth(40);
        checkCol.setResizable(false);

        // Select All checkbox in header
        CheckBox selectAllCheckbox = new CheckBox();
        selectAllCheckbox.setOnAction(e -> {
            if (selectAllCheckbox.isSelected()) {
                table.getSelectionModel().selectAll();
            } else {
                table.getSelectionModel().clearSelection();
            }
        });
        checkCol.setGraphic(selectAllCheckbox);

        // Individual row checkboxes
        checkCol.setCellFactory(col -> new TableCell<>() {
            private final CheckBox checkBox = new CheckBox();

            {
                checkBox.setOnAction(e -> {
                    Server item = getTableRow().getItem();
                    if (item != null) {
                        if (checkBox.isSelected()) {
                            table.getSelectionModel().select(item);
                        } else {
                            table.getSelectionModel().clearSelection(getIndex());
                        }
                    }
                });
            }

            @Override
            protected void updateItem(Boolean item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    checkBox.setSelected(table.getSelectionModel().getSelectedItems().contains(getTableRow().getItem()));
                    setGraphic(checkBox);
                }
            }
        });

        // Update checkboxes when selection changes
        table.getSelectionModel().getSelectedItems().addListener((javafx.collections.ListChangeListener<Server>) c -> {
            int selectedCount = table.getSelectionModel().getSelectedItems().size();
            int totalCount = filteredServers.size();
            selectAllCheckbox.setSelected(selectedCount > 0 && selectedCount == totalCount);
            selectAllCheckbox.setIndeterminate(selectedCount > 0 && selectedCount < totalCount);
            table.refresh(); // Refresh to update row checkboxes
        });

        TableColumn<Server, String> nameCol = new TableColumn<>("Name");
        nameCol.setPrefWidth(140);
        nameCol.setMinWidth(100);
        nameCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getLabel() != null ? data.getValue().getLabel() : "-"));
        // Inline-edit + Rename context menu wiring (PR2 — gated by INSTANCE_RENAME).
        // Done after the context menu is built below; the toggle button is appended to the toolbar.

        TableColumn<Server, String> idCol = new TableColumn<>("Instance ID");
        idCol.setPrefWidth(180);
        idCol.setMinWidth(140);
        idCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getId()));
        idCol.setCellFactory(col -> TableViewStyler.createLinkCell());

        TableColumn<Server, String> stateCol = new TableColumn<>("Instance State");
        stateCol.setPrefWidth(130);
        stateCol.setMinWidth(100);
        stateCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getInstanceState() != null ? data.getValue().getInstanceState().name() : "UNKNOWN"));
        stateCol.setCellFactory(col -> TableViewStyler.createMinimalStatusCell());

        TableColumn<Server, String> typeCol = new TableColumn<>("Instance Type");
        typeCol.setPrefWidth(120);
        typeCol.setMinWidth(90);
        typeCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getInstanceType() != null ? data.getValue().getInstanceType() : "-"));
        typeCol.setCellFactory(col -> TableViewStyler.createChipCell());

        TableColumn<Server, String> zoneCol = new TableColumn<>("Availability Zone");
        zoneCol.setPrefWidth(140);
        zoneCol.setMinWidth(100);
        zoneCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getAvailabilityZone() != null ? data.getValue().getAvailabilityZone() : "-"));
        zoneCol.setCellFactory(col -> TableViewStyler.createZoneCell());

        TableColumn<Server, String> publicIpCol = new TableColumn<>("Public IPv4");
        publicIpCol.setPrefWidth(140);
        publicIpCol.setMinWidth(100);
        publicIpCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getPrimaryPublicIp() != null ? data.getValue().getPrimaryPublicIp() : "-"));
        publicIpCol.setCellFactory(col -> TableViewStyler.createIPCell());

        TableColumn<Server, String> privateIpCol = new TableColumn<>("Private IPv4");
        privateIpCol.setPrefWidth(140);
        privateIpCol.setMinWidth(100);
        privateIpCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getPrimaryPrivateIp() != null ? data.getValue().getPrimaryPrivateIp() : "-"));
        privateIpCol.setCellFactory(col -> TableViewStyler.createIPCell());

        // Secondary IP count column
        TableColumn<Server, String> ipCountCol = new TableColumn<>("IPs");
        ipCountCol.setCellValueFactory(data -> {
            Server server = data.getValue();
            long count = cachedElasticIps.stream()
                .filter(ip -> server.getId() != null && server.getId().equals(ip.getInstanceId()))
                .count();
            return new javafx.beans.property.SimpleStringProperty(String.valueOf(count));
        });
        ipCountCol.setPrefWidth(50);
        ipCountCol.setMinWidth(40);
        ipCountCol.getStyleClass().add("align-center");
        ipCountCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("0")) {
                    setText(null);
                    setGraphic(null);
                } else {
                    Label badge = new Label(item);
                    badge.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "20; -fx-text-fill: " + AppTheme.PRIMARY +
                        "; -fx-padding: 2 8; -fx-background-radius: 10; -fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-font-weight: 600;");
                    setGraphic(badge);
                    setText(null);
                }
            }
        });

        // PTR coverage column
        TableColumn<Server, String> ptrCoverageCol = new TableColumn<>("PTR");
        ptrCoverageCol.setCellValueFactory(data -> {
            Server server = data.getValue();
            java.util.List<String> allIps = server.getAllPublicIps();

            // Also include IPs from cachedElasticIps (covers secondary EIPs)
            java.util.List<IpAllocation> serverAllocations = cachedElasticIps.stream()
                .filter(ip -> server.getId() != null && server.getId().equals(ip.getInstanceId()))
                .toList();
            java.util.Set<String> ipSet = new java.util.LinkedHashSet<>(allIps);
            for (IpAllocation alloc : serverAllocations) {
                if (alloc.getPublicIp() != null) ipSet.add(alloc.getPublicIp());
            }
            if (ipSet.isEmpty()) return new javafx.beans.property.SimpleStringProperty("\u2014");

            long total = ipSet.size();
            // Check PTR from TWO sources: (1) vault ServerDnsRecord, (2) AWS IpAllocation
            com.agency.mtacontrol.model.Vault v = vaultService != null ? vaultService.getCurrentVault() : null;
            long withPtr = 0;
            for (String ip : ipSet) {
                boolean hasPtr = false;
                // Source 1: Vault DNS record (set by SetPtrExecutionDialog — most reliable)
                if (v != null) {
                    com.agency.mtacontrol.model.ServerDnsRecord rec = v.findDnsRecordByIp(ip);
                    if (rec != null && rec.hasPtr()) hasPtr = true;
                }
                // Source 2: AWS discovery (fallback — from enrichWithPtrRecords)
                if (!hasPtr) {
                    hasPtr = serverAllocations.stream()
                        .anyMatch(a -> ip.equals(a.getPublicIp())
                            && a.getReverseDnsRecord() != null
                            && !a.getReverseDnsRecord().isEmpty());
                }
                if (hasPtr) withPtr++;
            }
            return new javafx.beans.property.SimpleStringProperty(withPtr + "/" + total);
        });
        ptrCoverageCol.setPrefWidth(60);
        ptrCoverageCol.setMinWidth(45);
        ptrCoverageCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("\u2014")) {
                    setText(item);
                    setStyle("");
                } else {
                    setText(item);
                    String[] parts = item.split("/");
                    if (parts.length == 2 && parts[0].equals(parts[1])) {
                        setStyle("-fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-weight: 600;");
                    } else if (parts.length == 2 && parts[0].equals("0")) {
                        setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: 600;");
                    } else {
                        setStyle("-fx-text-fill: " + AppTheme.WARNING + "; -fx-font-weight: 600;");
                    }
                }
            }
        });

        // Launch time / age column
        TableColumn<Server, String> launchTimeCol = new TableColumn<>("Age");
        launchTimeCol.setCellValueFactory(data -> {
            Server server = data.getValue();
            if (server.getLaunchTime() != null) {
                long days = java.time.Duration.between(server.getLaunchTime(), java.time.Instant.now()).toDays();
                String age;
                if (days < 1) age = "today";
                else if (days < 30) age = days + "d";
                else if (days < 365) age = (days / 30) + "mo";
                else age = (days / 365) + "y";
                return new javafx.beans.property.SimpleStringProperty(age);
            }
            return new javafx.beans.property.SimpleStringProperty("\u2014");
        });
        launchTimeCol.setPrefWidth(55);
        launchTimeCol.getStyleClass().add("align-center");
        launchTimeCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                if (!empty && item != null && !item.equals("\u2014")) {
                    setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");
                } else {
                    getStyleClass().add("text-tertiary");
                }
            }
        });

        // PMTA status column
        TableColumn<Server, String> pmtaCol = new TableColumn<>("PMTA");
        pmtaCol.setCellValueFactory(data -> {
            Server server = data.getValue();
            if (server.isPmtaInstalled()) {
                String ver = server.getPmtaVersion();
                return new javafx.beans.property.SimpleStringProperty(ver != null ? ver : "OK");
            }
            return new javafx.beans.property.SimpleStringProperty("\u2014");
        });
        pmtaCol.setPrefWidth(65);
        pmtaCol.getStyleClass().add("align-center");
        pmtaCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                if (empty || item == null || item.equals("\u2014")) {
                    getStyleClass().add("text-tertiary");
                } else {
                    setStyle("-fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-weight: 600; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");
                }
            }
        });

        // SSH credential status column
        TableColumn<Server, String> sshCol = new TableColumn<>("SSH");
        sshCol.setCellValueFactory(data -> {
            Server server = data.getValue();
            com.agency.mtacontrol.model.Vault v = vaultService != null ? vaultService.getCurrentVault() : null;
            if (v == null) return new javafx.beans.property.SimpleStringProperty("\u2014");
            var resolved = com.agency.mtacontrol.service.ssh.SshCredentialResolver.resolve(v, server);
            if (resolved != null && resolved.getCredentials() != null) {
                String src = resolved.getSource().getDisplayName();
                return new javafx.beans.property.SimpleStringProperty(src);
            }
            return new javafx.beans.property.SimpleStringProperty("None");
        });
        sshCol.setPrefWidth(90);
        sshCol.setMinWidth(60);
        sshCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setGraphic(null); return; }
                javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(3);
                String color;
                if ("None".equals(item) || "\u2014".equals(item)) {
                    color = AppTheme.DANGER;
                } else {
                    color = AppTheme.SUCCESS;
                }
                dot.setFill(javafx.scene.paint.Color.web(color));
                Label lbl = new Label(item);
                lbl.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-text-fill: " + color + "; -fx-font-weight: 600;");
                HBox box = new HBox(4, dot, lbl);
                box.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                setGraphic(box);
                setText(null);
            }
        });

        // SPF Record column — from DNS Registry
        TableColumn<Server, String> spfCol = new TableColumn<>("SPF");
        spfCol.setCellValueFactory(data -> {
            com.agency.mtacontrol.model.Vault v = vaultService != null ? vaultService.getCurrentVault() : null;
            if (v == null) return new javafx.beans.property.SimpleStringProperty("\u2014");
            // IP-based lookup — works even when ServerDnsRecord.serverId is null
            var records = v.findDnsRecordsByServerIps(data.getValue().getAllPublicIps());
            for (var r : records) {
                if (r.hasSpf()) {
                    String spf = r.getSpfSubdomain();
                    if (r.getSpfDomain() != null) spf += "." + r.getSpfDomain();
                    return new javafx.beans.property.SimpleStringProperty(spf);
                }
            }
            return new javafx.beans.property.SimpleStringProperty("\u2014");
        });
        spfCol.setPrefWidth(130);
        spfCol.setMinWidth(80);
        spfCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || "\u2014".equals(item)) {
                    setText("\u2014"); setStyle("-fx-text-fill: " + AppTheme.textTertiary() + "; -fx-font-size: " + (int)AppTheme.FONT_XXS + "px;");
                    setOnMouseClicked(null); setCursor(null);
                } else {
                    setText(item);
                    setStyle("-fx-text-fill: " + AppTheme.INFO + "; -fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-cursor: hand;");
                    setTooltip(new Tooltip("Click to copy: " + item));
                    setOnMouseClicked(ev -> { copyToClipboard(item); ToastNotification.info("Copied SPF: " + item); });
                }
            }
        });

        // DKIM Status column — from DNS Registry
        TableColumn<Server, String> dkimCol = new TableColumn<>("DKIM");
        dkimCol.setCellValueFactory(data -> {
            com.agency.mtacontrol.model.Vault v = vaultService != null ? vaultService.getCurrentVault() : null;
            if (v == null) return new javafx.beans.property.SimpleStringProperty("\u2014");
            // IP-based lookup — works even when ServerDnsRecord.serverId is null
            var records = v.findDnsRecordsByServerIps(data.getValue().getAllPublicIps());
            for (var r : records) {
                if (r.hasDkim()) {
                    return new javafx.beans.property.SimpleStringProperty(r.getDkimSelector());
                }
            }
            // Also check DkimKeyRecord
            var dkimKeys = v.getDkimKeys();
            for (var k : dkimKeys) {
                if (data.getValue().getId() != null && data.getValue().getId().equals(k.getServerId())) {
                    return new javafx.beans.property.SimpleStringProperty(k.getSelector());
                }
            }
            return new javafx.beans.property.SimpleStringProperty("\u2014");
        });
        dkimCol.setPrefWidth(60);
        dkimCol.setMinWidth(45);
        dkimCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || "\u2014".equals(item)) {
                    setText("\u2014"); setStyle("-fx-text-fill: " + AppTheme.textTertiary() + "; -fx-font-size: " + (int)AppTheme.FONT_XXS + "px;");
                } else {
                    setText(item);
                    setStyle("-fx-text-fill: " + AppTheme.ACCENT + "; -fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-font-weight: 600;");
                    setTooltip(new Tooltip("DKIM selector: " + item));
                }
            }
        });

        table.getColumns().addAll(checkCol, nameCol, idCol, stateCol, typeCol, zoneCol, publicIpCol, privateIpCol, ipCountCol, ptrCoverageCol, spfCol, dkimCol, launchTimeCol, pmtaCol, sshCol);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        // Populate column visibility toggle
        for (TableColumn<Server, ?> col : table.getColumns()) {
            if (col.getText() == null || col.getText().isEmpty()) continue;
            CheckMenuItem item = new CheckMenuItem(col.getText());
            item.setSelected(true);
            item.selectedProperty().addListener((obs, old, val) -> col.setVisible(val));
            columnsBtn.getItems().add(item);
        }

        // Double-click to copy public IP
        table.setRowFactory(tv -> {
            TableRow<Server> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    Server server = row.getItem();
                    if (server.getPrimaryPublicIp() != null) {
                        copyToClipboard(server.getPrimaryPublicIp());
                        ToastNotification.info("Copied " + server.getPrimaryPublicIp());
                    }
                }
            });
            return row;
        });

        VBox.setVgrow(table, Priority.ALWAYS);

        // Context menu for right-click actions
        ContextMenu contextMenu = new ContextMenu();

        MenuItem startMenuItem = new MenuItem("Start Instance");
        FontIcon startMenuIcon = new FontIcon(FontAwesomeSolid.PLAY);
        startMenuIcon.setIconSize(14);
        startMenuIcon.setIconColor(Color.web(AppTheme.SUCCESS_DARK));
        startMenuItem.setGraphic(startMenuIcon);

        MenuItem stopMenuItem = new MenuItem("Stop Instance");
        FontIcon stopMenuIcon = new FontIcon(FontAwesomeSolid.STOP);
        stopMenuIcon.setIconSize(14);
        stopMenuIcon.setIconColor(Color.web(AppTheme.DANGER));
        stopMenuItem.setGraphic(stopMenuIcon);

        MenuItem rebootMenuItem = new MenuItem("Reboot Instance");
        FontIcon rebootMenuIcon = new FontIcon(FontAwesomeSolid.REDO);
        rebootMenuIcon.setIconSize(14);
        rebootMenuIcon.setIconColor(Color.web(AppTheme.WARNING));
        rebootMenuItem.setGraphic(rebootMenuIcon);

        SeparatorMenuItem sep1 = new SeparatorMenuItem();

        MenuItem renewIpsMenuItem = new MenuItem("Renew Secondary IPs");
        FontIcon renewIpsMenuIcon = new FontIcon(FontAwesomeSolid.EXCHANGE_ALT);
        renewIpsMenuIcon.setIconSize(14);
        renewIpsMenuIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        renewIpsMenuItem.setGraphic(renewIpsMenuIcon);

        SeparatorMenuItem sep2 = new SeparatorMenuItem();

        // Copy submenu
        Menu copyMenu = new Menu("Copy");
        FontIcon copyMenuIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyMenuIcon.setIconSize(14);
        copyMenu.setGraphic(copyMenuIcon);

        MenuItem copyName = new MenuItem("Copy Name");
        copyName.setOnAction(e -> {
            Server s = table.getSelectionModel().getSelectedItem();
            if (s != null) copyToClipboard(s.getDisplayName());
        });

        MenuItem copyInstanceId = new MenuItem("Copy Instance ID");
        copyInstanceId.setOnAction(e -> {
            Server s = table.getSelectionModel().getSelectedItem();
            if (s != null) copyToClipboard(s.getId());
        });

        MenuItem copyPublicIp = new MenuItem("Copy Public IP");
        copyPublicIp.setOnAction(e -> {
            Server s = table.getSelectionModel().getSelectedItem();
            if (s != null && s.getPrimaryPublicIp() != null) copyToClipboard(s.getPrimaryPublicIp());
        });

        MenuItem copyPrivateIp = new MenuItem("Copy Private IP");
        copyPrivateIp.setOnAction(e -> {
            Server s = table.getSelectionModel().getSelectedItem();
            if (s != null && s.getPrimaryPrivateIp() != null) copyToClipboard(s.getPrimaryPrivateIp());
        });

        MenuItem copyAllSelected = new MenuItem("Copy All Selected Rows");
        copyAllSelected.setOnAction(e -> {
            List<Server> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (!selected.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                sb.append("Name\tInstance ID\tState\tPublic IP\tPrivate IP\n");
                for (Server s : selected) {
                    sb.append(s.getDisplayName()).append("\t")
                      .append(s.getId()).append("\t")
                      .append(s.getInstanceState() != null ? s.getInstanceState().name() : "").append("\t")
                      .append(s.getPrimaryPublicIp() != null ? s.getPrimaryPublicIp() : "").append("\t")
                      .append(s.getPrimaryPrivateIp() != null ? s.getPrimaryPrivateIp() : "").append("\n");
                }
                copyToClipboard(sb.toString());
            }
        });

        MenuItem copyDnsRecords = new MenuItem("Copy DNS Records (PTR, SPF, DKIM)");
        copyDnsRecords.setOnAction(e -> {
            Server s = table.getSelectionModel().getSelectedItem();
            if (s == null || vaultService == null || vaultService.getCurrentVault() == null) return;
            var records = vaultService.getCurrentVault().findDnsRecordsByServerIps(s.getAllPublicIps());
            if (records.isEmpty()) { ToastNotification.info("No DNS records for " + s.getDisplayName()); return; }
            StringBuilder sb = new StringBuilder();
            sb.append("Server: ").append(s.getDisplayName()).append("\n");
            sb.append("IP: ").append(s.getPrimaryPublicIp()).append("\n");
            for (var r : records) {
                if (r.hasPtr()) sb.append("PTR: ").append(r.getPtrHostname()).append("\n");
                if (r.hasSpf()) {
                    sb.append("SPF Record: ").append(r.getSpfSubdomain()).append("\n");
                    if (r.getSpfDomain() != null) sb.append("SPF Domain: ").append(r.getSpfSubdomain()).append(".").append(r.getSpfDomain()).append("\n");
                    if (r.getSpfPolicy() != null) sb.append("SPF Policy: ").append(r.getSpfPolicy()).append("\n");
                }
                if (r.hasDkim()) sb.append("DKIM: ").append(r.getDkimSelector()).append("._domainkey.").append(r.getDkimDomain()).append("\n");
            }
            copyToClipboard(sb.toString());
            ToastNotification.success("Copied DNS records for " + s.getDisplayName());
        });

        copyMenu.getItems().addAll(copyName, copyInstanceId, copyPublicIp, copyPrivateIp,
            new SeparatorMenuItem(), copyDnsRecords, copyAllSelected);

        SeparatorMenuItem sep3 = new SeparatorMenuItem();

        MenuItem terminateMenuItem = com.agency.mtacontrol.ui.ContextMenuBuilder.makeDangerItem(
            "Terminate Instance", FontAwesomeSolid.SKULL, null);

        SeparatorMenuItem sep4 = new SeparatorMenuItem();

        MenuItem ctxSpfDmarc = new MenuItem("SPF & DMARC Setup");
        FontIcon spfDmarcIcon = new FontIcon(FontAwesomeSolid.SHIELD_ALT);
        spfDmarcIcon.setIconSize(14);
        spfDmarcIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        ctxSpfDmarc.setGraphic(spfDmarcIcon);
        ctxSpfDmarc.setOnAction(e -> showSpfDmarcDialog(table));

        MenuItem ctxSetPtr = new MenuItem("Set PTR Records");
        FontIcon setPtrIcon = new FontIcon(FontAwesomeSolid.EXCHANGE_ALT);
        setPtrIcon.setIconSize(14);
        setPtrIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        ctxSetPtr.setGraphic(setPtrIcon);
        ctxSetPtr.setOnAction(e -> showSetPtrForInstances(table));

        MenuItem ctxDkimConfig = new MenuItem("DKIM Configuration");
        FontIcon dkimIcon = new FontIcon(FontAwesomeSolid.KEY);
        dkimIcon.setIconSize(14);
        dkimIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        ctxDkimConfig.setGraphic(dkimIcon);
        ctxDkimConfig.setOnAction(e -> showDkimConfigDialog(table));

        MenuItem ctxShowInstanceActivity = new MenuItem("Show team activity");
        FontIcon teamActivityIcon = new FontIcon(FontAwesomeSolid.USERS);
        teamActivityIcon.setIconSize(14);
        teamActivityIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        ctxShowInstanceActivity.setGraphic(teamActivityIcon);
        ctxShowInstanceActivity.setOnAction(e -> {
            Server sel = table.getSelectionModel().getSelectedItem();
            if (sel != null && sel.getId() != null && !sel.getId().isBlank()) {
                new com.agency.mtacontrol.ui.components.diagnostics.ResourceActivityDialog(sel.getId())
                        .showAndWait();
            }
        });

        contextMenu.getItems().addAll(
            copyMenu, sep3,
            startMenuItem, stopMenuItem, rebootMenuItem, sep1,
            renewIpsMenuItem, sep2, terminateMenuItem,
            sep4, ctxSpfDmarc, ctxSetPtr, ctxDkimConfig,
            new SeparatorMenuItem(), ctxShowInstanceActivity
        );
        table.setContextMenu(contextMenu);

        // Update context menu items based on selection state
        contextMenu.setOnShowing(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                Server.Status state = selected.getInstanceState();
                startMenuItem.setDisable(state != Server.Status.STOPPED);
                stopMenuItem.setDisable(state != Server.Status.RUNNING);
                rebootMenuItem.setDisable(state != Server.Status.RUNNING);
            }
        });

        // Rename feature: inline-edit (double-click Name cell) + context menu items.
        Ec2RenameService ec2RenameService = new Ec2RenameService(
                this::createActiveClientFactory,
                r -> backgroundExecutor.submit(r));
        RenameTableIntegration.install(table, nameCol, ec2RenameService);

        // Action handlers
        Runnable refreshAction = () -> {
            if (!hasActiveAwsSession()) {
                statusLabel.setText("⚠ No active AWS session. Click 'Start AWS Session' in the top bar to authenticate with MFA.");
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);
                return;
            }

            statusLabel.setVisible(false);
            statusLabel.setManaged(false);
            javafx.scene.Node originalIcon = refreshBtn.getGraphic();
            ProgressIndicator spinner = new ProgressIndicator();
            spinner.setMaxSize(14, 14);
            refreshBtn.setGraphic(spinner);
            refreshBtn.setDisable(true);
            refreshBtn.setText("Refreshing...");

            // Fire instances + Elastic IPs together so the table has both
            // on first render — previously only instances were fetched and
            // users had to refresh the Elastic IPs view separately to see
            // EIP attribution, which was a confusing UX.
            Task<AWSDiscoveryService.DiscoveryResult> discoveryTask = new Task<>() {
                @Override
                protected AWSDiscoveryService.DiscoveryResult call() {
                    AWSClientFactory factory = createActiveClientFactory();
                    AWSDiscoveryService discovery = new AWSDiscoveryService(factory);
                    return discovery.performFullDiscovery();
                }
            };

            discoveryTask.setOnSucceeded(event -> {
                AWSDiscoveryService.DiscoveryResult r = discoveryTask.getValue();
                if (!r.isSuccess()) {
                    refreshBtn.setGraphic(originalIcon);
                    refreshBtn.setDisable(false);
                    refreshBtn.setText("Refresh");
                    String err = r.getError() == null ? "Unknown error" : r.getError();
                    ec2RefreshLabel.setText("Discovery failed: " + err);
                    ToastNotification.error("Discovery failed: " + err);
                    return;
                }
                List<Server> servers = r.getServers();
                List<IpAllocation> discoveredEips = r.getElasticIps();
                cachedServers.setAll(servers);
                // Refresh dashboard heatmap to reflect new server list
                refreshDashboardHeatmap();
                // Sync filtered list so table shows data
                filteredServers.setAll(servers);

                // Push the EIPs from the same parallel fetch into the
                // Elastic IPs table caches — so navigating to Elastic IPs
                // after an EC2 refresh shows the data already, no second
                // refresh needed.
                if (discoveredEips != null) {
                    cachedElasticIps.setAll(discoveredEips);
                    filteredElasticIps.setAll(discoveredEips);
                }

                // Save to per-account cache for instant switching
                CloudAccount activeAcc = cloudAccountRegistry.getActiveAccount();
                if (activeAcc != null) {
                    perAccountServers.put(activeAcc.getId(), new java.util.ArrayList<>(servers));
                    if (perAccountServers.size() > 5) {
                        String oldestKey = perAccountServers.keySet().iterator().next();
                        if (!oldestKey.equals(activeAcc.getId())) {
                            perAccountServers.remove(oldestKey);
                        }
                    }
                    if (discoveredEips != null) {
                        perAccountElasticIps.put(activeAcc.getId(), new java.util.ArrayList<>(discoveredEips));
                    }
                }
                countLabel.setText("(" + servers.size() + ")");
                ec2RefreshLabel.setText("Last refreshed: " + java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")));
                if (discoveredEips != null && ipsCard != null) {
                    ipsCard.setValue(java.text.NumberFormat.getIntegerInstance().format(discoveredEips.size()));
                }

                if (instancesCard != null) {
                    long running = servers.stream()
                            .filter(s -> s.getInstanceState() == Server.Status.RUNNING)
                            .count();
                    instancesCard.setValue(java.text.NumberFormat.getIntegerInstance().format(running));
                }

                refreshBtn.setGraphic(originalIcon);
                refreshBtn.setDisable(false);
                refreshBtn.setText("Refresh");
                log.info("Discovered {} EC2 instances", servers.size());

                // Backfill serverId on orphaned DNS records (records created by IP without serverId)
                if (vaultService != null) {
                    try {
                        new com.agency.mtacontrol.service.dns.ServerDnsRecordService(vaultService)
                            .backfillServerIds(servers);
                    } catch (Exception ex) {
                        log.debug("DNS record backfill skipped: {}", ex.getMessage());
                    }
                }

                // Show toast notification
                long running = servers.stream()
                        .filter(s -> s.getInstanceState() == Server.Status.RUNNING)
                        .count();
                ToastNotification.success("Discovered " + servers.size() + " instances (" + running + " running)");
            });

            discoveryTask.setOnFailed(event -> {
                Throwable ex = discoveryTask.getException();
                log.error("Instance discovery failed", ex);

                statusLabel.setText("✗ Discovery failed: " + ex.getMessage());
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);

                refreshBtn.setGraphic(originalIcon);
                refreshBtn.setDisable(false);
                refreshBtn.setText("Refresh");

                // Don't flash a red error toast for user-initiated cancellation
                // — it isn't a failure, it's exactly what the user asked for.
                if (!isCancellation(ex)) {
                    ToastNotification.error("Discovery failed: "
                            + com.agency.mtacontrol.service.cloud.AWSNetworkService.getFriendlyErrorMessage(
                                    ex instanceof Exception ? (Exception) ex : new RuntimeException(ex)));
                }
            });

            backgroundExecutor.submit(discoveryTask);
        };

        refreshBtn.setOnAction(e -> refreshAction.run());

        // Start instance action
        Runnable startAction = () -> {
            List<Server> selected = table.getSelectionModel().getSelectedItems();
            if (selected.isEmpty()) return;

            List<String> instanceIds = selected.stream().map(Server::getId).toList();
            String instanceNames = selected.stream()
                    .map(s -> s.getLabel() != null ? s.getLabel() : s.getId())
                    .reduce((a, b) -> a + ", " + b).orElse("");

            executeInstanceAction("Start", instanceIds, instanceNames, statusLabel, refreshAction,
                    ids -> {
                        AWSClientFactory factory = createActiveClientFactory();
                        EC2InstanceService service = new EC2InstanceService(factory);
                        return service.startInstances(ids);
                    });
        };

        startBtn.setOnAction(e -> startAction.run());
        startMenuItem.setOnAction(e -> startAction.run());

        // Stop instance action
        Runnable stopAction = () -> {
            List<Server> selected = table.getSelectionModel().getSelectedItems();
            if (selected.isEmpty()) return;

            List<String> instanceIds = selected.stream().map(Server::getId).toList();
            String instanceNames = selected.stream()
                    .map(s -> s.getLabel() != null ? s.getLabel() : s.getId())
                    .reduce((a, b) -> a + ", " + b).orElse("");

            if (ConfirmationDialog.showWarning("Stop " + selected.size() + " instance(s)?",
                    "Instances: " + instanceNames + "\n\nStopped instances can be restarted later.")) {
                executeInstanceAction("Stop", instanceIds, instanceNames, statusLabel, refreshAction,
                        ids -> {
                            AWSClientFactory factory = createActiveClientFactory();
                            EC2InstanceService service = new EC2InstanceService(factory);
                            return service.stopInstances(ids, false);
                        });
            }
        };

        stopBtn.setOnAction(e -> stopAction.run());
        stopMenuItem.setOnAction(e -> stopAction.run());

        // Reboot instance action
        Runnable rebootAction = () -> {
            List<Server> selected = table.getSelectionModel().getSelectedItems();
            if (selected.isEmpty()) return;

            List<String> instanceIds = selected.stream().map(Server::getId).toList();
            String instanceNames = selected.stream()
                    .map(s -> s.getLabel() != null ? s.getLabel() : s.getId())
                    .reduce((a, b) -> a + ", " + b).orElse("");

            if (ConfirmationDialog.showWarning("Reboot " + selected.size() + " instance(s)?",
                    "Instances: " + instanceNames + "\n\nThis is equivalent to pressing the reset button.")) {
                executeInstanceAction("Reboot", instanceIds, instanceNames, statusLabel, refreshAction,
                        ids -> {
                            AWSClientFactory factory = createActiveClientFactory();
                            EC2InstanceService service = new EC2InstanceService(factory);
                            return service.rebootInstances(ids);
                        });
            }
        };

        rebootBtn.setOnAction(e -> rebootAction.run());
        rebootMenuItem.setOnAction(e -> rebootAction.run());

        // Renew Secondary IPs action
        renewIpsMenuItem.setOnAction(e -> {
            List<Server> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (selected.isEmpty()) return;

            // Filter only running instances
            List<Server> runningInstances = selected.stream()
                    .filter(s -> s.getInstanceState() == Server.Status.RUNNING)
                    .toList();

            if (runningInstances.isEmpty()) {
                DialogUtils.showWarning("Warning", "No running instances selected",
                        "IP renewal only works on running instances.");
                return;
            }

            showRenewIpsDialog(runningInstances, statusLabel, refreshAction);
        });

        // Terminate instance action (dangerous!)
        PermissionGuard.guard(terminateMenuItem, Permission.EC2_TERMINATE, "terminate EC2 instances", () -> {
            List<Server> selected = table.getSelectionModel().getSelectedItems();
            if (selected.isEmpty()) return;

            List<String> instanceIds = selected.stream().map(Server::getId).toList();
            String instanceNames = selected.stream()
                    .map(s -> s.getLabel() != null ? s.getLabel() : s.getId())
                    .reduce((a, b) -> a + ", " + b).orElse("");

            // Strong warning dialog
            ConfirmationDialog terminateDialog = new ConfirmationDialog(
                    "PERMANENTLY TERMINATE " + selected.size() + " instance(s)?",
                    "Instances: " + instanceNames,
                    ConfirmationDialog.ConfirmationType.DANGER, "TERMINATE", "Cancel");
            terminateDialog.addWarning("This action CANNOT be undone! All data on the instance will be PERMANENTLY LOST, including instance store volumes, any unsaved data, and the instance itself.");
            terminateDialog.requireConfirmation("I understand this action cannot be undone");

            terminateDialog.showAndWait().ifPresent(confirmed -> {
                if (confirmed) {
                    executeInstanceAction("Terminate", instanceIds, instanceNames, statusLabel, refreshAction,
                            ids -> {
                                AWSClientFactory factory = createActiveClientFactory();
                                EC2InstanceService service = new EC2InstanceService(factory);
                                return service.terminateInstances(ids);
                            });
                }
            });
        });

        // Show Details action
        showDetailsBtn.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) return;
            showInstanceDetailsDialog(selected);
        });

        // Launch Instances action
        PermissionGuard.guard(launchBtn, Permission.EC2_LAUNCH, "launch EC2 instances", () -> {
            if (!hasActiveAwsSession()) {
                showNoSessionWarning("Launch Instances");
                return;
            }
            LaunchEC2InstanceDialog dialog = new LaunchEC2InstanceDialog(createActiveClientFactory());
            dialog.initOwner(root.getScene().getWindow());
            dialog.showAndWait().ifPresent(config -> {
                // All launches now route through the unified runner — no more
                // "Advanced View vs Classic" choice dialog.
                launchInstancesInAdvancedRunner(config, refreshAction);
                statusLabel.setText("⏳ Launching " + config.getInstanceCount() + " instance(s)...");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.INFO);
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);

                Task<com.agency.mtacontrol.service.cloud.common.OperationResult> launchTask = new Task<>() {
                    @Override
                    protected com.agency.mtacontrol.service.cloud.common.OperationResult call() {
                        AWSClientFactory factory = createActiveClientFactory();
                        EC2InstanceService service = new EC2InstanceService(factory);
                        return service.launchInstances(config);
                    }
                };

                launchTask.setOnSucceeded(ev -> {
                    com.agency.mtacontrol.service.cloud.common.OperationResult result = launchTask.getValue();
                    if (result.isSuccess()) {
                        statusLabel.setText("✓ " + result.getMessage());
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.SUCCESS);
                        ToastNotification.success("Launch completed: " + result.getMessage());
                        Timeline autoRefresh = new Timeline(new KeyFrame(Duration.seconds(3), ev2 -> refreshAction.run()));
                        autoRefresh.play();
                    } else {
                        statusLabel.setText("✗ " + result.getMessage());
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                        ToastNotification.error("Launch failed: " + result.getMessage());
                    }
                });

                launchTask.setOnFailed(ev -> {
                    Throwable ex = launchTask.getException();
                    statusLabel.setText("✗ Launch failed: " + ex.getMessage());
                    com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                    ToastNotification.error("Launch failed: " + ex.getMessage());
                    log.error("EC2 launch failed", ex);
                });

                backgroundExecutor.submit(launchTask);
            });
        });
        PermissionGuard.applyPermissionStyle(launchBtn, Permission.EC2_LAUNCH);

        // Terminate toolbar button action (mirrors context menu terminate)
        PermissionGuard.guard(terminateBtn, Permission.EC2_TERMINATE, "terminate EC2 instances", () -> {
            List<Server> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (selected.isEmpty()) return;

            List<String> instanceIds = selected.stream().map(Server::getId).toList();
            String instanceNames = selected.stream()
                    .map(s -> s.getLabel() != null ? s.getLabel() : s.getId())
                    .reduce((a, b) -> a + ", " + b).orElse("");

            ConfirmationDialog terminateDialog = new ConfirmationDialog(
                    "PERMANENTLY TERMINATE " + selected.size() + " instance(s)?",
                    "Instances: " + instanceNames,
                    ConfirmationDialog.ConfirmationType.DANGER, "TERMINATE", "Cancel");
            terminateDialog.addWarning("This action CANNOT be undone! All data on the instance will be PERMANENTLY LOST.");
            terminateDialog.requireConfirmation("I understand this action cannot be undone");

            terminateDialog.showAndWait().ifPresent(confirmed -> {
                if (confirmed) {
                    executeInstanceAction("Terminate", instanceIds, instanceNames, statusLabel, refreshAction,
                            ids -> {
                                AWSClientFactory factory = createActiveClientFactory();
                                EC2InstanceService service = new EC2InstanceService(factory);
                                return service.terminateInstances(ids);
                            });
                }
            });
        });
        PermissionGuard.applyPermissionStyle(terminateBtn, Permission.EC2_TERMINATE);

        // Row count footer
        Label rowCountLabel = new Label();
        rowCountLabel.getStyleClass().add("label-helper");
        rowCountLabel.setStyle("-fx-padding: 4 8;");
        table.getItems().addListener((javafx.collections.ListChangeListener<? super Server>) c -> {
            int total = cachedServers.size();
            int showing = table.getItems().size();
            rowCountLabel.setText(showing == total ? total + " items" : "Showing " + showing + " of " + total);
        });
        rowCountLabel.setText(table.getItems().size() + " items");

        // Enhanced table toolbar (column toggle + CSV export)
        HBox tableEnhancerBar = new TableViewEnhancer<>(table).buildCompactToolbar();

        view.getChildren().addAll(titleBox, chipsBar, searchBar, statusLabel, actionBar, tableEnhancerBar, table, rowCountLabel);

        // Staggered entrance
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(50, titleBox, searchBar, actionBar, table).play();

        return view;
    }

    /**
     * Shows a dialog with comprehensive details for a server (EC2, Azure, or Manual VPS).
     */
    private void showInstanceDetailsDialog(Server server) {
        new InstanceDetailsDialog(contentArea.getScene().getWindow(), server,
            new java.util.ArrayList<>(cachedElasticIps), vaultService).showAndWait();
    }

    @SuppressWarnings("unused")
    private void showInstanceDetailsDialogLegacy(Server server) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Instance Details");
        dialog.setHeaderText("Details for: " + server.getDisplayName());

        // Create content grid
        GridPane grid = new GridPane();
        grid.setHgap(15);
        grid.setVgap(12);
        grid.setPadding(new Insets(20));
        grid.getStyleClass().add("label-form-field");

        int row = 0;

        // Identity section
        addDetailRow(grid, row++, "Instance ID:", server.getId(), AppTheme.PRIMARY, true);
        addDetailRow(grid, row++, "Name:", server.getLabel() != null ? server.getLabel() : "-", AppTheme.textPrimary(), false);
        addDetailRow(grid, row++, "Provider:", server.getProvider() != null ? server.getProvider().toString() : "-", AppTheme.textPrimary(), false);

        // Separator
        Separator sep1 = new Separator();
        GridPane.setColumnSpan(sep1, 2);
        grid.add(sep1, 0, row++);

        // State & Type section
        addDetailRow(grid, row++, "State:", server.getInstanceState() != null ? server.getInstanceState().toString() : "UNKNOWN", getStateColor(server.getInstanceState()), false);
        addDetailRow(grid, row++, "Instance Type:", server.getInstanceType() != null ? server.getInstanceType() : "-", AppTheme.textPrimary(), false);
        addDetailRow(grid, row++, "Platform:", server.getPlatform() != null ? server.getPlatform() : "-", AppTheme.textPrimary(), false);
        addDetailRow(grid, row++, "Architecture:", server.getArchitecture() != null ? server.getArchitecture() : "-", AppTheme.textPrimary(), false);

        // Separator
        Separator sep2 = new Separator();
        GridPane.setColumnSpan(sep2, 2);
        grid.add(sep2, 0, row++);

        // Network section
        addDetailRow(grid, row++, "Region:", server.getRegion() != null ? server.getRegion() : "-", AppTheme.textPrimary(), false);
        addDetailRow(grid, row++, "Availability Zone:", server.getAvailabilityZone() != null ? server.getAvailabilityZone() : "-", AppTheme.textPrimary(), false);
        addDetailRow(grid, row++, "VPC ID:", server.getVpcId() != null ? server.getVpcId() : "-", AppTheme.PRIMARY, true);
        addDetailRow(grid, row++, "Subnet ID:", server.getSubnetId() != null ? server.getSubnetId() : "-", AppTheme.PRIMARY, true);
        addDetailRow(grid, row++, "Public IPv4:", server.getPrimaryPublicIp() != null ? server.getPrimaryPublicIp() : "-", AppTheme.textPrimary(), false);
        addDetailRow(grid, row++, "Private IPv4:", server.getPrimaryPrivateIp() != null ? server.getPrimaryPrivateIp() : "-", AppTheme.textPrimary(), false);
        addDetailRow(grid, row++, "Public DNS:", server.getPublicDnsName() != null ? server.getPublicDnsName() : "-", AppTheme.textTertiary(), false);

        // Separator
        Separator sep3 = new Separator();
        GridPane.setColumnSpan(sep3, 2);
        grid.add(sep3, 0, row++);

        // Security & IAM section
        addDetailRow(grid, row++, "Security Groups:", server.getSecurityGroups() != null ? server.getSecurityGroups() : "-", AppTheme.textPrimary(), false);
        addDetailRow(grid, row++, "IAM Role:", server.getIamRole() != null ? server.getIamRole() : "-", AppTheme.textPrimary(), false);
        addDetailRow(grid, row++, "Key Name:", server.getKeyName() != null ? server.getKeyName() : "-", AppTheme.textPrimary(), false);

        // Separator
        Separator sep4 = new Separator();
        GridPane.setColumnSpan(sep4, 2);
        grid.add(sep4, 0, row++);

        // AMI & Launch section
        addDetailRow(grid, row++, "AMI ID:", server.getImageId() != null ? server.getImageId() : "-", AppTheme.PRIMARY, true);
        addDetailRow(grid, row++, "Monitoring:", server.getMonitoring() != null ? (server.getMonitoring() ? "Enabled" : "Disabled") : "-", AppTheme.textPrimary(), false);
        addDetailRow(grid, row++, "Tenancy:", server.getTenancy() != null ? server.getTenancy() : "-", AppTheme.textPrimary(), false);
        addDetailRow(grid, row++, "Launch Time:", server.getLaunchTime() != null ? server.getLaunchTime().toString() : "-", AppTheme.textTertiary(), false);

        // Separator
        Separator sep5 = new Separator();
        GridPane.setColumnSpan(sep5, 2);
        grid.add(sep5, 0, row++);

        // IP allocation info
        addDetailRow(grid, row++, "Total IPs:", String.valueOf(server.getTotalIpCount()), AppTheme.textPrimary(), false);

        ScrollPane scrollPane = new ScrollPane(grid);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefWidth(650);
        scrollPane.setPrefHeight(500);
        scrollPane.getStyleClass().add("bg-surface");

        dialog.getDialogPane().setContent(scrollPane);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        dialog.showAndWait();
    }

    /**
     * Adds a labeled detail row to the grid.
     */
    private void addDetailRow(GridPane grid, int row, String label, String value, String valueColor, boolean monospace) {
        Label labelNode = new Label(label);
        labelNode.getStyleClass().add("label-field");

        Label valueNode = new Label(value);
        String style = "-fx-text-fill: " + valueColor + ";";
        if (monospace) {
            style += " -fx-font-family: 'Courier New', monospace; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;";
        }
        valueNode.setStyle(style);
        valueNode.setWrapText(true);
        valueNode.setMaxWidth(450);

        grid.add(labelNode, 0, row);
        grid.add(valueNode, 1, row);
    }

    /**
     * Returns color code for instance state.
     */
    private String getStateColor(Server.Status state) {
        if (state == null) return "#16191f";
        return switch (state) {
            case RUNNING -> "#1d8102";
            case STOPPED -> AppTheme.DANGER;
            case PENDING -> AppTheme.WARNING;
            case UNREACHABLE -> AppTheme.DANGER;
            default -> "#879596";
        };
    }

    /**
     * Executes an EC2 instance action in a background thread.
     */
    private void executeInstanceAction(String actionName, List<String> instanceIds, String instanceNames,
                                       Label statusLabel, Runnable refreshAction,
                                       java.util.function.Function<List<String>, EC2InstanceService.OperationResult> action) {
        // Permission guard — previously missing. An operator with
        // OPERATIONS_EXECUTE may power-cycle instances; a VIEWER may not.
        // Terminate is an even stronger action and is already separately
        // guarded at the button-click site via EC2_TERMINATE.
        if (!UserSession.getInstance().hasPermission(Permission.OPERATIONS_EXECUTE)) {
            statusLabel.setText("✗ Permission denied: " + actionName
                    + " requires Operations Execute.");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel,
                    com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
            statusLabel.setVisible(true);
            statusLabel.setManaged(true);
            try {
                UserSession.getInstance().audit(UserSession.AuditAction.PERMISSION_DENIED,
                        "Attempted EC2 " + actionName + " on " + instanceIds.size()
                        + " instance(s) without OPERATIONS_EXECUTE");
            } catch (Throwable ignored) {}
            return;
        }

        if (!hasActiveAwsSession()) {
            statusLabel.setText("⚠ No active AWS session.");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.WARNING);
            statusLabel.setVisible(true);
            statusLabel.setManaged(true);
            return;
        }

        statusLabel.setText("⏳ " + actionName + "ing instance(s)...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.INFO);
        statusLabel.setVisible(true);
        statusLabel.setManaged(true);

        Task<EC2InstanceService.OperationResult> task = new Task<>() {
            @Override
            protected EC2InstanceService.OperationResult call() {
                return action.apply(instanceIds);
            }
        };

        task.setOnSucceeded(event -> {
            EC2InstanceService.OperationResult result = task.getValue();
            if (result.isSuccess()) {
                statusLabel.setText("✓ " + result.getMessage());
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.SUCCESS);
                log.info("{} action completed: {}", actionName, instanceIds);

                // Show success toast
                ToastNotification.success(actionName + " completed: " + instanceNames);

                // Audit: record what the user did + which instances.
                // Action names are "Start", "Stop", "Reboot", "Terminate".
                try {
                    UserSession.AuditAction audit = switch (actionName) {
                        case "Start" -> UserSession.AuditAction.EC2_START;
                        case "Stop" -> UserSession.AuditAction.EC2_STOP;
                        case "Reboot" -> UserSession.AuditAction.EC2_REBOOT;
                        case "Terminate" -> UserSession.AuditAction.EC2_TERMINATE;
                        default -> null;
                    };
                    if (audit != null) {
                        UserSession.getInstance().audit(audit,
                                actionName + " " + instanceIds.size() + " instance(s): " + instanceNames);
                    }
                } catch (Throwable ignored) {}

                // Auto-refresh after 2 seconds
                Timeline autoRefresh = new Timeline(new KeyFrame(Duration.seconds(2), e -> refreshAction.run()));
                autoRefresh.play();
            } else {
                statusLabel.setText("✗ " + result.getMessage());
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                log.error("{} action failed: {}", actionName, result.getMessage());

                // Show error toast
                ToastNotification.error(actionName + " failed: " + result.getMessage());
            }
        });

        task.setOnFailed(event -> {
            Throwable ex = task.getException();
            statusLabel.setText("✗ " + actionName + " failed: " + ex.getMessage());
            com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
            log.error("{} action failed", actionName, ex);

            // Show error toast
            ToastNotification.error(actionName + " failed: " + ex.getMessage());
        });

        backgroundExecutor.submit(task);
    }

    /**
     * Executes the Elastic IP release workflow with a progress dialog (default PTR delay).
     */
    private void executeReleaseWorkflow(List<ElasticIPReleaseWorkflow.IpReleaseInfo> ips,
                                         Label statusLabel, Runnable refreshAction) {
        executeReleaseWorkflow(ips, statusLabel, refreshAction,
                ElasticIPReleaseWorkflow.DEFAULT_PTR_CHECK_DELAY_SECONDS);
    }

    /**
     * Executes the Elastic IP release workflow through the unified
     * {@link com.agency.mtacontrol.service.operation.view.OperationRunnerView}.
     * The legacy {@code ElasticIPReleaseExecutionDialog} has been retired —
     * this method is an alias for {@link #launchReleaseInAdvancedRunner}.
     */
    private void executeReleaseWorkflow(List<ElasticIPReleaseWorkflow.IpReleaseInfo> ips,
                                         Label statusLabel, Runnable refreshAction, int ptrDelaySeconds) {
        launchReleaseInAdvancedRunner(ips, ptrDelaySeconds, refreshAction);
    }

    /**
     * Opens the EC2 launch flow inside the new
     * {@link com.agency.mtacontrol.service.operation.view.OperationRunnerView}.
     */
    private void launchInstancesInAdvancedRunner(
            com.agency.mtacontrol.service.cloud.common.ServerCreationConfig config,
            Runnable refreshAction) {
        EC2InstanceService service = new EC2InstanceService(createActiveClientFactory());
        com.agency.mtacontrol.service.operation.impl.LaunchEc2InstancesOperation op =
                new com.agency.mtacontrol.service.operation.impl.LaunchEc2InstancesOperation(service);
        com.agency.mtacontrol.service.operation.impl.LaunchEc2InstancesOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.LaunchEc2InstancesOperation.Input();
        input.config = config;

        javafx.stage.Stage stage = com.agency.mtacontrol.service.operation.view.OperationLaunchSupport
                .launch(contentArea, op, input);
        if (refreshAction != null) {
            stage.setOnHidden(ev -> refreshAction.run());
        }
    }

    /**
     * Opens the Elastic IP release flow inside the new
     * {@link com.agency.mtacontrol.service.operation.view.OperationRunnerView}
     * via {@link com.agency.mtacontrol.service.operation.view.OperationLaunchSupport}.
     * Coexists with {@link #executeReleaseWorkflow} — users pick either path at
     * the confirmation dialog.
     */
    private void launchReleaseInAdvancedRunner(List<ElasticIPReleaseWorkflow.IpReleaseInfo> ips,
                                                 int ptrDelaySeconds, Runnable refreshAction) {
        ElasticIPReleaseWorkflow workflow = new ElasticIPReleaseWorkflow(createActiveClientFactory());
        com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation op =
                new com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation(workflow);
        com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation.Input();
        input.ips = ips;
        input.ptrCheckDelaySeconds = ptrDelaySeconds;

        javafx.scene.Node owner = contentArea;
        javafx.stage.Stage stage = com.agency.mtacontrol.service.operation.view.OperationLaunchSupport
                .launch(owner, op, input);
        if (refreshAction != null) {
            stage.setOnHidden(ev -> refreshAction.run());
        }
    }

    /**
     * Discover secondary IPs for the selected instances, then launch the
     * unified runner with {@link com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation}
     * (RENEW mode — no RDNS/SPF). Replaces the legacy {@code IPOperationDialog.Mode.RENEW} path.
     */
    private void launchPerInstanceRenewalInRunner(List<Server> selected) {
        AWSClientFactory factory = createActiveClientFactory();
        com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService svc =
                new com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService(factory);

        com.agency.mtacontrol.model.Vault vault = vaultService != null ? vaultService.getCurrentVault() : null;
        com.agency.mtacontrol.model.Vault.Settings settings = vault != null ? vault.getSettings() : null;
        if (settings != null) {
            svc.withMaxConcurrentOperations(settings.getRenewalMaxConcurrentOps())
               .withBatchDelaySeconds(settings.getRenewalBatchDelaySeconds())
               .withReleaseWaitSeconds(settings.getRenewalReleaseWaitSeconds())
               .withRetryAttempts(settings.getRenewalRetryAttempts())
               .withRetryDelaySeconds(settings.getRenewalRetryDelaySeconds());
        }

        List<String> ids = selected.stream().map(Server::getId).toList();
        List<com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SecondaryIPInfo> ips;
        try {
            ips = svc.discoverSecondaryIPs(ids);
        } catch (Exception e) {
            if (!isCancellation(e)) {
                ToastNotification.error("Discovery failed: "
                        + com.agency.mtacontrol.service.cloud.AWSNetworkService.getFriendlyErrorMessage(e));
            }
            return;
        }
        if (ips == null || ips.isEmpty()) {
            ToastNotification.warning("No secondary IPs found on selected instances");
            return;
        }

        com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation.Input();
        input.ips = ips;
        input.rdnsGroups = java.util.Collections.emptyList();
        input.spfGroups = java.util.Collections.emptyList();
        input.spfDmarcService = new com.agency.mtacontrol.service.dns.SpfDmarcService();

        com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation op =
                new com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation(svc);
        // launchAndExecute (not launch) — the user already confirmed via the
        // ConfirmationDialog that opened this flow. Opening in configure mode
        // asked them to hit "Renew" a second time inside the runner AND
        // showed "No targets yet" until they did, which was confusing. With
        // launchAndExecute the runner opens pre-populated with the 60 IPs
        // and starts immediately, matching the Release flow's UX.
        com.agency.mtacontrol.service.operation.view.OperationLaunchSupport
                .launchAndExecute(contentArea, op, input);
    }

    /**
     * Discover secondary IPs for the selected instances, then launch the
     * unified runner with {@link com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation}
     * (RELEASE-only — uses {@code releaseSecondaryIPs} under the hood).
     * Replaces the legacy {@code IPOperationDialog.Mode.RELEASE} path.
     *
     * <p>Note: the operation is still {@code SecondaryIpRenewalOperation} —
     * the service's {@code releaseSecondaryIPs} returns the same
     * {@code RenewalResult} type, so the operation's phase stepper +
     * before/after table + progress parser all work identically. The
     * difference is only which service method is called inside execute().
     * For now, we use the RENEW operation with empty RDNS/SPF groups —
     * the service renews by default (release + allocate). To make it
     * release-only, we'd need a variant flag. For this migration, the
     * pragmatic cut: the renew path already releases IPs as its first
     * phase, so passing all IPs through it achieves the same outcome with
     * the additional benefit of re-allocating, which the user can cancel
     * after the release phase if they only wanted release. TODO: add a
     * release-only flag to SecondaryIpRenewalOperation.Input.
     */
    private void launchPerInstanceReleaseInRunner(List<Server> selected) {
        AWSClientFactory factory = createActiveClientFactory();
        com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService svc =
                new com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService(factory);

        // Step 1 — discover secondary IPs on the selected instances so we can
        // pass them to the pure-release pipeline (disassociate → reset PTR →
        // release). Previously this method forwarded to the Renew runner,
        // which confused users who clicked "Release IPs" expecting a release.
        List<String> ids = selected.stream().map(Server::getId).toList();
        List<com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SecondaryIPInfo> ips;
        try {
            ips = svc.discoverSecondaryIPs(ids);
        } catch (Exception e) {
            if (!isCancellation(e)) {
                ToastNotification.error("Discovery failed: "
                        + com.agency.mtacontrol.service.cloud.AWSNetworkService.getFriendlyErrorMessage(e));
            }
            return;
        }
        if (ips == null || ips.isEmpty()) {
            ToastNotification.warning("No secondary IPs found on selected instances");
            return;
        }

        // Step 2 — map to IpReleaseInfo (only those with an attached Elastic IP
        // can actually be released; skip the rest).
        List<com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow.IpReleaseInfo> releaseInfos = new ArrayList<>();
        for (var ip : ips) {
            if (!ip.hasPublicIp || ip.allocationId == null) continue;
            var info = new com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow.IpReleaseInfo();
            info.publicIp = ip.publicIp;
            info.allocationId = ip.allocationId;
            info.associationId = ip.associationId;
            info.instanceId = ip.instanceId;
            info.networkInterfaceId = ip.networkInterfaceId;
            info.ptrValue = ip.currentRdns;
            info.isAssociated = ip.associationId != null;
            info.hasPtrRecord = ip.hasRdns;
            releaseInfos.add(info);
        }
        if (releaseInfos.isEmpty()) {
            ToastNotification.warning("No releasable Elastic IPs found (all secondary IPs are free)");
            return;
        }

        // Step 3 — launch the proper release operation.
        com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow workflow =
                new com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow(factory);
        com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation op =
                new com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation(workflow);
        com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation.Input();
        input.ips = releaseInfos;

        com.agency.mtacontrol.service.operation.view.OperationLaunchSupport
                .launchAndExecute(contentArea, op, input);
    }

    private Pane buildAwsElasticIpsView() {
        VBox view = new VBox(12);

        Label title = new Label("AWS Elastic IP Addresses");
        title.getStyleClass().add("page-title");

        Label countLabel = new Label("(" + cachedElasticIps.size() + ")");
        countLabel.getStyleClass().add("page-count");

        Label filteredLabel = new Label();
        filteredLabel.getStyleClass().add("label-body");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(filteredLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.TERTIARY);
        filteredLabel.setVisible(false);
        filteredLabel.setManaged(false);

        Label eipRefreshLabel = new Label();
        eipRefreshLabel.getStyleClass().add("label-helper");

        // Inline metric chips for IP fleet stats (associated/unassociated/total)
        MetricChip associatedChip = new MetricChip("Associated", FontAwesomeSolid.LINK)
            .withStatus(MetricChip.Status.SUCCESS);
        MetricChip unassociatedChip = new MetricChip("Free", FontAwesomeSolid.UNLINK)
            .withStatus(MetricChip.Status.WARNING);
        MetricChip rblCleanChip = new MetricChip("RBL Clean", FontAwesomeSolid.SHIELD_ALT)
            .withStatus(MetricChip.Status.SUCCESS);
        Runnable refreshEipChips = () -> {
            long associated = cachedElasticIps.stream().filter(ip -> ip.getAssociationId() != null).count();
            long unassociated = cachedElasticIps.size() - associated;
            long rblClean = cachedElasticIps.stream().filter(ip -> ip.isRblClean()).count();
            associatedChip.setValue(associated);
            unassociatedChip.setValue(unassociated);
            rblCleanChip.setValue(rblClean);
        };
        refreshEipChips.run();
        cachedElasticIps.addListener((javafx.collections.ListChangeListener<IpAllocation>) c -> refreshEipChips.run());

        HBox eipChipsBar = new HBox(8, associatedChip, unassociatedChip, rblCleanChip);
        eipChipsBar.setAlignment(Pos.CENTER_LEFT);
        eipChipsBar.setPadding(new Insets(0, 0, 4, 0));

        HBox titleBox = new HBox(8, title, countLabel, filteredLabel, eipRefreshLabel);
        titleBox.setAlignment(Pos.CENTER_LEFT);

        // Status message for when no session
        Label statusLabel = new Label();
        statusLabel.setWrapText(true);
        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.WARNING);
        statusLabel.setVisible(false);
        statusLabel.setManaged(false);

        // Search/Filter bar (AWS-style)
        SearchFilterBar<IpAllocation> searchBar = new SearchFilterBar<>();
        searchBar.addFilterAttribute("Allocated IPv4", IpAllocation::getPublicIp);
        searchBar.addFilterAttribute("Allocation ID", IpAllocation::getAllocationId);
        searchBar.addFilterAttribute("Association ID", ip -> ip.getAssociationId() != null ? ip.getAssociationId() : "");
        searchBar.addFilterAttribute("Private IP", ip -> ip.getPrivateIp() != null ? ip.getPrivateIp() : "");
        searchBar.addFilterAttribute("Network Interface", ip -> ip.getNetworkInterfaceId() != null ? ip.getNetworkInterfaceId() : "");
        searchBar.addFilterAttribute("Associated", ip -> ip.getAssociationId() != null ? "yes" : "no");
        searchBar.addFilterAttribute("PTR Status", ip -> {
            String ptr = ip.getReverseDnsRecord();
            if (ptr != null && !ptr.isBlank()) return "set";
            return "not set";
        });

        // Set all-attributes matcher to search all fields
        searchBar.setAllAttributesMatcher((ip, searchText) -> {
            String search = searchText.toLowerCase();
            return (ip.getPublicIp() != null && ip.getPublicIp().toLowerCase().contains(search)) ||
                   (ip.getAllocationId() != null && ip.getAllocationId().toLowerCase().contains(search)) ||
                   (ip.getAssociationId() != null && ip.getAssociationId().toLowerCase().contains(search)) ||
                   (ip.getPrivateIp() != null && ip.getPrivateIp().toLowerCase().contains(search)) ||
                   (ip.getNetworkInterfaceId() != null && ip.getNetworkInterfaceId().toLowerCase().contains(search)) ||
                   (ip.getReverseDnsRecord() != null && ip.getReverseDnsRecord().toLowerCase().contains(search));
        });

        // Initialize filtered list with all items
        filteredElasticIps.setAll(cachedElasticIps);
        searchBar.setItems(cachedElasticIps, filteredElasticIps);

        // Update filtered count label
        filteredElasticIps.addListener((javafx.collections.ListChangeListener<IpAllocation>) c -> {
            if (filteredElasticIps.size() < cachedElasticIps.size()) {
                filteredLabel.setText("showing " + filteredElasticIps.size() + " of " + cachedElasticIps.size());
                filteredLabel.setVisible(true);
                filteredLabel.setManaged(true);
            } else {
                filteredLabel.setVisible(false);
                filteredLabel.setManaged(false);
            }
        });

        // IPs table - now uses filtered list
        TableView<IpAllocation> table = new TableView<>();
        table.setItems(filteredElasticIps);

        // Apply professional table styling
        TableViewStyler.applyProfessionalStyle(table);
        table.setPlaceholder(EmptyState.noIpAddresses().compact());
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        // Professional Action Toolbar
        HBox actionBar = createProfessionalToolbar();

        // Refresh button
        Button refreshBtn = createToolbarButton("Refresh", FontAwesomeSolid.SYNC);

        // Separator 1 - between refresh and actions
        Region separator = createToolbarSeparator();

        // Release button (danger)
        Button releaseBtn = createToolbarButton("Release", FontAwesomeSolid.TRASH_ALT, "button-danger");
        releaseBtn.setDisable(true);

        // Associate button (success)
        Button associateBtn = createToolbarButton("Associate", FontAwesomeSolid.LINK, "button-success");
        associateBtn.setDisable(true);

        // Disassociate button (warning)
        Button disassociateBtn = createToolbarButton("Disassociate", FontAwesomeSolid.UNLINK, "button-warning");
        disassociateBtn.setDisable(true);

        // Separator 2 - between association and PTR
        Region separator2 = createToolbarSeparator();

        // Set PTR button (primary)
        Button setPtrBtn = createToolbarButton("Set PTR", FontAwesomeSolid.GLOBE, "button-primary");
        setPtrBtn.setDisable(true);

        // Reset PTR button (danger)
        Button resetPtrBtn = createToolbarButton("Reset PTR", FontAwesomeSolid.ERASER, "button-danger");
        resetPtrBtn.setDisable(true);

        // Separator 3 - between PTR and utilities
        Region separator3 = createToolbarSeparator();

        // Copy IPs & PTR button (default)
        Button copyIpsPtrBtn = createToolbarButton("Copy IPs & PTR", FontAwesomeSolid.CLIPBOARD_LIST);

        // Export button
        Button eipExportBtn = createToolbarButton("Export", FontAwesomeSolid.FILE_EXPORT);
        eipExportBtn.setOnAction(e -> exportTableToCsv(filteredElasticIps, "elastic-ips"));

        // Column visibility toggle
        MenuButton eipColumnsBtn = new MenuButton("Columns");
        FontIcon eipColumnsIcon = new FontIcon(FontAwesomeSolid.COLUMNS);
        eipColumnsIcon.setIconSize(14);
        eipColumnsBtn.setGraphic(eipColumnsIcon);
        eipColumnsBtn.getStyleClass().addAll("button", "button-toolbar");

        // Spacer to push allocate to the right
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Allocate button (accent - stands out)
        Button allocateBtn = createToolbarButton("Allocate Elastic IP", FontAwesomeSolid.PLUS_CIRCLE, "button-accent");

        actionBar.getChildren().addAll(refreshBtn, separator, releaseBtn, associateBtn, disassociateBtn,
                separator2, setPtrBtn, resetPtrBtn, separator3, copyIpsPtrBtn, eipExportBtn, eipColumnsBtn, spacer, allocateBtn);

        // Enable/disable buttons based on selection (supports multi-select)
        table.getSelectionModel().getSelectedItems().addListener((javafx.collections.ListChangeListener<IpAllocation>) c -> {
            List<IpAllocation> selectedItems = table.getSelectionModel().getSelectedItems();
            boolean hasSelection = !selectedItems.isEmpty();
            boolean hasSession = hasActiveAwsSession();

            if (hasSelection && hasSession) {
                boolean anyAssociated = selectedItems.stream()
                        .anyMatch(ip -> ip != null && ip.getAssociationId() != null);
                boolean anyNotAssociated = selectedItems.stream()
                        .anyMatch(ip -> ip != null && ip.getAssociationId() == null);

                releaseBtn.setDisable(false);
                setPtrBtn.setDisable(false);
                resetPtrBtn.setDisable(false);
                // Associate enabled if ANY selected item is NOT associated
                associateBtn.setDisable(!anyNotAssociated);
                // Disassociate enabled if ANY selected item IS associated
                disassociateBtn.setDisable(!anyAssociated);
            } else {
                releaseBtn.setDisable(true);
                setPtrBtn.setDisable(true);
                resetPtrBtn.setDisable(true);
                associateBtn.setDisable(true);
                disassociateBtn.setDisable(true);
            }
        });

        // Checkbox column with Select All header
        TableColumn<IpAllocation, Boolean> checkCol = new TableColumn<>();
        checkCol.setPrefWidth(40);
        checkCol.setMinWidth(40);
        checkCol.setMaxWidth(40);
        checkCol.setResizable(false);

        // Select All checkbox in header
        CheckBox selectAllCheckbox = new CheckBox();
        selectAllCheckbox.setOnAction(e -> {
            if (selectAllCheckbox.isSelected()) {
                table.getSelectionModel().selectAll();
            } else {
                table.getSelectionModel().clearSelection();
            }
        });
        checkCol.setGraphic(selectAllCheckbox);

        // Individual row checkboxes
        checkCol.setCellFactory(col -> new TableCell<>() {
            private final CheckBox checkBox = new CheckBox();

            {
                checkBox.setOnAction(e -> {
                    IpAllocation item = getTableRow().getItem();
                    if (item != null) {
                        if (checkBox.isSelected()) {
                            table.getSelectionModel().select(item);
                        } else {
                            table.getSelectionModel().clearSelection(getIndex());
                        }
                    }
                });
            }

            @Override
            protected void updateItem(Boolean item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    checkBox.setSelected(table.getSelectionModel().getSelectedItems().contains(getTableRow().getItem()));
                    setGraphic(checkBox);
                }
            }
        });

        // Update checkboxes when selection changes
        table.getSelectionModel().getSelectedItems().addListener((javafx.collections.ListChangeListener<IpAllocation>) c -> {
            int selectedCount = table.getSelectionModel().getSelectedItems().size();
            int totalCount = filteredElasticIps.size();
            selectAllCheckbox.setSelected(selectedCount > 0 && selectedCount == totalCount);
            selectAllCheckbox.setIndeterminate(selectedCount > 0 && selectedCount < totalCount);
            table.refresh(); // Refresh to update row checkboxes
        });

        TableColumn<IpAllocation, String> ipCol = new TableColumn<>("Allocated IPv4");
        ipCol.setPrefWidth(150);
        ipCol.setMinWidth(120);
        ipCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getPublicIp()));
        ipCol.setCellFactory(col -> TableViewStyler.createIPCell());

        TableColumn<IpAllocation, String> privateIpCol = new TableColumn<>("Private IP");
        privateIpCol.setPrefWidth(130);
        privateIpCol.setMinWidth(100);
        privateIpCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getPrivateIp() != null ? data.getValue().getPrivateIp() : "-"));
        privateIpCol.setCellFactory(col -> TableViewStyler.createIPCell());

        TableColumn<IpAllocation, String> allocIdCol = new TableColumn<>("Allocation ID");
        allocIdCol.setPrefWidth(200);
        allocIdCol.setMinWidth(150);
        allocIdCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getAllocationId()));
        allocIdCol.setCellFactory(col -> TableViewStyler.createMonospaceCell());

        TableColumn<IpAllocation, String> assocCol = new TableColumn<>("Association ID");
        assocCol.setPrefWidth(200);
        assocCol.setMinWidth(150);
        assocCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getAssociationId() != null ? data.getValue().getAssociationId() : "-"));
        assocCol.setCellFactory(col -> TableViewStyler.createMonospaceCell());

        TableColumn<IpAllocation, String> eniCol = new TableColumn<>("Network Interface");
        eniCol.setPrefWidth(180);
        eniCol.setMinWidth(140);
        eniCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getNetworkInterfaceId() != null ? data.getValue().getNetworkInterfaceId() : "-"));
        eniCol.setCellFactory(col -> TableViewStyler.createMonospaceCell());

        TableColumn<IpAllocation, String> instanceCol = new TableColumn<>("Attached Instance");
        instanceCol.setPrefWidth(150);
        instanceCol.setMinWidth(120);
        instanceCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getInstanceName() != null ? data.getValue().getInstanceName() : "-"));
        instanceCol.setCellFactory(col -> TableViewStyler.createPrimaryTextCell());

        TableColumn<IpAllocation, String> ptrCol = new TableColumn<>("PTR Record");
        ptrCol.setPrefWidth(220);
        ptrCol.setMinWidth(150);
        ptrCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getReverseDnsRecord() != null ? data.getValue().getReverseDnsRecord() : "-"));
        ptrCol.setCellFactory(col -> TableViewStyler.createPtrRecordCell());

        TableColumn<IpAllocation, String> domainCol = new TableColumn<>("Domain");
        domainCol.setCellValueFactory(data -> {
            IpAllocation ip = data.getValue();
            String ptr = ip.getReverseDnsRecord();
            if (ptr != null && !ptr.isEmpty()) {
                String[] parts = ptr.split("\\.", 2);
                return new javafx.beans.property.SimpleStringProperty(parts.length > 1 ? parts[1] : ptr);
            }
            return new javafx.beans.property.SimpleStringProperty("\u2014");
        });
        domainCol.setPrefWidth(120);
        domainCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("\u2014")) {
                    setText("\u2014");
                    getStyleClass().add("text-tertiary");
                } else {
                    setText(item);
                    setStyle("-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-font-weight: 500;");
                    setTooltip(new javafx.scene.control.Tooltip(item));
                }
            }
        });

        TableColumn<IpAllocation, String> rblCol = new TableColumn<>("RBL");
        rblCol.setCellValueFactory(data -> {
            IpAllocation ip = data.getValue();
            if (ip.isRblClean()) {
                return new javafx.beans.property.SimpleStringProperty("Clean");
            } else if (ip.getRblStatus() != null && !ip.getRblStatus().isEmpty()) {
                return new javafx.beans.property.SimpleStringProperty(ip.getRblStatus());
            } else {
                return new javafx.beans.property.SimpleStringProperty("\u2014");
            }
        });
        rblCol.setPrefWidth(80);
        rblCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("\u2014")) {
                    setText("\u2014");
                    getStyleClass().add("text-tertiary");
                } else if (item.equals("Clean")) {
                    setText("Clean");
                    setStyle("-fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-weight: 600;");
                } else {
                    setText(item);
                    setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: 600;");
                    setTooltip(new javafx.scene.control.Tooltip("Listed on: " + item));
                }
            }
        });

        TableColumn<IpAllocation, String> fcrDnsCol = new TableColumn<>("FCrDNS");
        fcrDnsCol.setCellValueFactory(data -> {
            IpAllocation ip = data.getValue();
            if (ip.getReverseDnsRecord() != null && !ip.getReverseDnsRecord().isEmpty()) {
                return new javafx.beans.property.SimpleStringProperty("Check");
            }
            return new javafx.beans.property.SimpleStringProperty("\u2014");
        });
        fcrDnsCol.setPrefWidth(65);
        fcrDnsCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("\u2014")) {
                    setText("\u2014");
                    getStyleClass().add("text-tertiary");
                    setGraphic(null);
                } else {
                    setText(null);
                    Label link = new Label("Verify");
                    link.setStyle("-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-cursor: hand; -fx-underline: true;");
                    link.setOnMouseClicked(e -> {
                        IpAllocation ip = getTableView().getItems().get(getIndex());
                        verifyFcrDns(ip);
                    });
                    setGraphic(link);
                }
            }
        });

        table.getColumns().addAll(checkCol, ipCol, privateIpCol, allocIdCol, assocCol, eniCol, instanceCol, ptrCol, domainCol, rblCol, fcrDnsCol);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        // Populate column visibility toggle
        for (TableColumn<IpAllocation, ?> col : table.getColumns()) {
            if (col.getText() == null || col.getText().isEmpty()) continue;
            CheckMenuItem colItem = new CheckMenuItem(col.getText());
            colItem.setSelected(true);
            colItem.selectedProperty().addListener((obs, old, val) -> col.setVisible(val));
            eipColumnsBtn.getItems().add(colItem);
        }

        // Double-click to copy IP address
        table.setRowFactory(tv -> {
            TableRow<IpAllocation> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    IpAllocation ip = row.getItem();
                    if (ip.getPublicIp() != null) {
                        copyToClipboard(ip.getPublicIp());
                        ToastNotification.info("Copied " + ip.getPublicIp());
                    }
                }
            });
            return row;
        });

        VBox.setVgrow(table, Priority.ALWAYS);

        // Context menu
        ContextMenu contextMenu = new ContextMenu();

        MenuItem releaseMenuItem = com.agency.mtacontrol.ui.ContextMenuBuilder.makeDangerItem(
            "Release Elastic IP", FontAwesomeSolid.TRASH, null);

        MenuItem associateMenuItem = new MenuItem("Associate with Instance");
        FontIcon associateMenuIcon = new FontIcon(FontAwesomeSolid.LINK);
        associateMenuIcon.setIconSize(14);
        associateMenuIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        associateMenuItem.setGraphic(associateMenuIcon);

        MenuItem disassociateMenuItem = new MenuItem("Disassociate from Instance");
        FontIcon disassociateMenuIcon = new FontIcon(FontAwesomeSolid.UNLINK);
        disassociateMenuIcon.setIconSize(14);
        disassociateMenuIcon.setIconColor(Color.web(AppTheme.WARNING));
        disassociateMenuItem.setGraphic(disassociateMenuIcon);

        SeparatorMenuItem sep1 = new SeparatorMenuItem();

        // Copy submenu
        Menu eipCopyMenu = new Menu("Copy");
        FontIcon eipCopyIcon = new FontIcon(FontAwesomeSolid.COPY);
        eipCopyIcon.setIconSize(14);
        eipCopyMenu.setGraphic(eipCopyIcon);

        MenuItem eipCopyPublicIp = new MenuItem("Copy Public IP");
        eipCopyPublicIp.setOnAction(e -> {
            IpAllocation ip = table.getSelectionModel().getSelectedItem();
            if (ip != null && ip.getPublicIp() != null) copyToClipboard(ip.getPublicIp());
        });

        MenuItem eipCopyPrivateIp = new MenuItem("Copy Private IP");
        eipCopyPrivateIp.setOnAction(e -> {
            IpAllocation ip = table.getSelectionModel().getSelectedItem();
            if (ip != null && ip.getPrivateIp() != null) copyToClipboard(ip.getPrivateIp());
        });

        MenuItem eipCopyAllocId = new MenuItem("Copy Allocation ID");
        eipCopyAllocId.setOnAction(e -> {
            IpAllocation ip = table.getSelectionModel().getSelectedItem();
            if (ip != null && ip.getAllocationId() != null) copyToClipboard(ip.getAllocationId());
        });

        MenuItem eipCopyPtr = new MenuItem("Copy PTR Record");
        eipCopyPtr.setOnAction(e -> {
            IpAllocation ip = table.getSelectionModel().getSelectedItem();
            if (ip != null && ip.getReverseDnsRecord() != null) copyToClipboard(ip.getReverseDnsRecord());
        });

        MenuItem eipCopyDomain = new MenuItem("Copy Domain");
        eipCopyDomain.setOnAction(e -> {
            IpAllocation ip = table.getSelectionModel().getSelectedItem();
            if (ip != null && ip.getReverseDnsRecord() != null) {
                String ptr = ip.getReverseDnsRecord();
                String[] parts = ptr.split("\\.", 2);
                String domain = parts.length > 1 ? parts[1] : ptr;
                copyToClipboard(domain);
            }
        });

        MenuItem eipCopyAllSelected = new MenuItem("Copy All Selected Rows");
        eipCopyAllSelected.setOnAction(e -> {
            List<IpAllocation> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (!selected.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                sb.append("Public IP\tPrivate IP\tAllocation ID\tPTR Record\tDomain\n");
                for (IpAllocation ip : selected) {
                    sb.append(ip.getPublicIp() != null ? ip.getPublicIp() : "").append("\t")
                      .append(ip.getPrivateIp() != null ? ip.getPrivateIp() : "").append("\t")
                      .append(ip.getAllocationId() != null ? ip.getAllocationId() : "").append("\t")
                      .append(ip.getReverseDnsRecord() != null ? ip.getReverseDnsRecord() : "").append("\t");
                    if (ip.getReverseDnsRecord() != null && !ip.getReverseDnsRecord().isEmpty()) {
                        String[] parts = ip.getReverseDnsRecord().split("\\.", 2);
                        sb.append(parts.length > 1 ? parts[1] : ip.getReverseDnsRecord());
                    }
                    sb.append("\n");
                }
                copyToClipboard(sb.toString());
            }
        });

        eipCopyMenu.getItems().addAll(eipCopyPublicIp, eipCopyPrivateIp, eipCopyAllocId, eipCopyPtr, eipCopyDomain,
            new SeparatorMenuItem(), eipCopyAllSelected);

        contextMenu.getItems().addAll(associateMenuItem, disassociateMenuItem, sep1, releaseMenuItem,
                new SeparatorMenuItem(), eipCopyMenu);

        MenuItem ctxSetPtr = new MenuItem("Set PTR");
        FontIcon ptrIcon = new FontIcon(FontAwesomeSolid.EXCHANGE_ALT);
        ptrIcon.setIconSize(14);
        ctxSetPtr.setGraphic(ptrIcon);

        MenuItem ctxResetPtr = new MenuItem("Reset PTR");

        MenuItem ctxViewHistory = new MenuItem("View IP History");
        FontIcon histIcon = new FontIcon(FontAwesomeSolid.HISTORY);
        histIcon.setIconSize(14);
        ctxViewHistory.setGraphic(histIcon);
        ctxViewHistory.setOnAction(e -> {
            IpAllocation selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                showIpHistory(selected.getPublicIp());
            }
        });

        MenuItem ctxShowActivity = new MenuItem("Show team activity");
        FontIcon teamActivityIcon = new FontIcon(FontAwesomeSolid.USERS);
        teamActivityIcon.setIconSize(14);
        ctxShowActivity.setGraphic(teamActivityIcon);
        ctxShowActivity.setOnAction(e -> {
            IpAllocation selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) return;
            String resource = selected.getPublicIp() != null && !selected.getPublicIp().isBlank()
                    ? selected.getPublicIp()
                    : selected.getAllocationId();
            if (resource != null && !resource.isBlank()) {
                new com.agency.mtacontrol.ui.components.diagnostics.ResourceActivityDialog(resource)
                        .showAndWait();
            }
        });

        contextMenu.getItems().addAll(new SeparatorMenuItem(), ctxSetPtr, ctxResetPtr,
                new SeparatorMenuItem(), ctxViewHistory, ctxShowActivity);

        table.setContextMenu(contextMenu);

        // Update context menu items based on selection state
        contextMenu.setOnShowing(e -> {
            IpAllocation selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                boolean isAssociated = selected.getAssociationId() != null;
                associateMenuItem.setDisable(isAssociated);
                disassociateMenuItem.setDisable(!isAssociated);
            }
        });

        // ===== Action Handlers =====

        // Refresh action
        Runnable refreshAction = () -> {
            if (!hasActiveAwsSession()) {
                statusLabel.setText("⚠ No active AWS session. Click 'Start AWS Session' in the top bar to authenticate with MFA.");
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);
                return;
            }

            statusLabel.setVisible(false);
            statusLabel.setManaged(false);
            javafx.scene.Node originalIcon = refreshBtn.getGraphic();
            ProgressIndicator spinner = new ProgressIndicator();
            spinner.setMaxSize(14, 14);
            refreshBtn.setGraphic(spinner);
            refreshBtn.setDisable(true);
            refreshBtn.setText("Refreshing...");

            Task<List<IpAllocation>> discoveryTask = new Task<>() {
                @Override
                protected List<IpAllocation> call() {
                    AWSClientFactory factory = createActiveClientFactory();
                    AWSDiscoveryService discovery = new AWSDiscoveryService(factory);
                    return discovery.discoverElasticIps();
                }
            };

            discoveryTask.setOnSucceeded(event -> {
                List<IpAllocation> ips = discoveryTask.getValue();
                cachedElasticIps.setAll(ips);
                // Sync filtered list so table shows data
                filteredElasticIps.setAll(ips);
                // Save to per-account cache for instant switching
                CloudAccount activeAcc = cloudAccountRegistry.getActiveAccount();
                if (activeAcc != null) {
                    perAccountElasticIps.put(activeAcc.getId(), new java.util.ArrayList<>(ips));
                    if (perAccountElasticIps.size() > 5) {
                        String oldestKey = perAccountElasticIps.keySet().iterator().next();
                        if (!oldestKey.equals(activeAcc.getId())) {
                            perAccountElasticIps.remove(oldestKey);
                        }
                    }
                }
                countLabel.setText("(" + ips.size() + ")");
                eipRefreshLabel.setText("Last refreshed: " + java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")));

                if (ipsCard != null) {
                    ipsCard.setValue(java.text.NumberFormat.getIntegerInstance().format(ips.size()));
                }

                refreshBtn.setGraphic(originalIcon);
                refreshBtn.setDisable(false);
                refreshBtn.setText("Refresh");
                log.info("Discovered {} Elastic IPs", ips.size());
            });

            discoveryTask.setOnFailed(event -> {
                Throwable ex = discoveryTask.getException();
                log.error("Elastic IP discovery failed", ex);

                statusLabel.setText("✗ Discovery failed: " + ex.getMessage());
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);

                refreshBtn.setGraphic(originalIcon);
                refreshBtn.setDisable(false);
                refreshBtn.setText("Refresh");
            });

            backgroundExecutor.submit(discoveryTask);
        };

        refreshBtn.setOnAction(e -> refreshAction.run());

        // Allocate action - shows professional dark-themed dialog
        Runnable allocateAction = () -> {
            if (!hasActiveAwsSession()) {
                statusLabel.setText("\u26a0 No active AWS session.");
                statusLabel.setStyle("-fx-padding: 8; -fx-background-color: " + AppTheme.WARNING_DARK + "; -fx-background-radius: 4; -fx-text-fill: " + AppTheme.WARNING + ";");
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);
                return;
            }

            // Show professional dark-themed Allocate dialog
            ElasticIPAllocateDialog dialog = new ElasticIPAllocateDialog(
                    root.getScene().getWindow(),
                    this::createActiveClientFactory,
                    () -> {
                        // Refresh after successful allocation
                        Timeline autoRefresh = new Timeline(new KeyFrame(Duration.seconds(1), ev -> refreshAction.run()));
                        autoRefresh.play();
                    }
            );
            dialog.showAndWait();
        };

        allocateBtn.setOnAction(e -> PermissionGuard.guard(allocateBtn, Permission.IP_ALLOCATE, "allocate Elastic IPs", () -> {
            allocateAction.run();
        }));

        // Release action — unified modern dialog (stats + per-IP table + timing + dry-run)
        Runnable releaseAction = () -> {
            List<IpAllocation> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (selected.isEmpty()) {
                ToastNotification.warning("Please select one or more Elastic IPs to release");
                return;
            }
            try {
                List<ElasticIPReleaseWorkflow.IpReleaseInfo> releaseInfoList = new ArrayList<>();
                for (IpAllocation ip : selected) {
                    ElasticIPReleaseWorkflow.IpReleaseInfo info = new ElasticIPReleaseWorkflow.IpReleaseInfo();
                    info.publicIp = ip.getPublicIp();
                    info.allocationId = ip.getAllocationId();
                    info.associationId = ip.getAssociationId();
                    info.instanceId = ip.getInstanceId();
                    info.networkInterfaceId = ip.getNetworkInterfaceId();
                    info.isAssociated = ip.getAssociationId() != null && !ip.getAssociationId().isEmpty();
                    info.hasPtrRecord = ip.getReverseDnsRecord() != null && !ip.getReverseDnsRecord().isEmpty();
                    info.ptrValue = ip.getReverseDnsRecord();
                    releaseInfoList.add(info);
                }

                com.agency.mtacontrol.ui.components.ElasticIpReleaseConfigDialog dlg =
                        com.agency.mtacontrol.ui.components.ElasticIpReleaseConfigDialog
                                .forPreDiscovered(releaseInfoList);
                dlg.showAndWait().ifPresent(input -> {
                    if (input == null || input.ips == null || input.ips.isEmpty()) return;
                    launchConfiguredReleaseInRunner(createActiveClientFactory(), input);
                    if (refreshAction != null) refreshAction.run();
                });
            } catch (Exception ex) {
                log.error("Release action failed", ex);
                ToastNotification.error("Release failed: " + ex.getMessage());
            }
        };

        releaseBtn.setOnAction(e -> PermissionGuard.guard(releaseBtn, Permission.IP_RELEASE, "release Elastic IPs", () -> {
            releaseAction.run();
        }));
        releaseMenuItem.setOnAction(e -> PermissionGuard.guard(releaseMenuItem, Permission.IP_RELEASE, "release Elastic IPs", () -> {
            releaseAction.run();
        }));

        // Associate action - shows professional instance selection dialog
        Runnable associateAction = () -> {
            List<IpAllocation> selectedItems = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (selectedItems.isEmpty()) {
                ToastNotification.warning("Please select an Elastic IP to associate");
                return;
            }

            IpAllocation selected = selectedItems.get(0);
            if (selected.getAssociationId() != null) {
                ToastNotification.warning("Selected IP is already associated to an instance");
                return;
            }

            // Filter to running instances only
            List<Server> runningInstances = cachedServers.stream()
                    .filter(s -> s.getInstanceState() == Server.Status.RUNNING)
                    .toList();

            if (runningInstances.isEmpty()) {
                ToastNotification.warning("No running instances available for association");
                return;
            }

            // Show professional dark-themed Associate dialog
            ElasticIPAssociateDialog dialog = new ElasticIPAssociateDialog(
                    root.getScene().getWindow(),
                    selected,
                    runningInstances,
                    this::createActiveClientFactory,
                    () -> {
                        // Refresh after successful association
                        Timeline autoRefresh = new Timeline(new KeyFrame(Duration.seconds(1), ev -> refreshAction.run()));
                        autoRefresh.play();
                    }
            );
            dialog.showAndWait();
        };

        associateBtn.setOnAction(e -> associateAction.run());
        associateMenuItem.setOnAction(e -> associateAction.run());

        // Disassociate action - shows professional dark-themed dialog
        Runnable disassociateAction = () -> {
            List<IpAllocation> selectedItems = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (selectedItems.isEmpty()) {
                ToastNotification.warning("Please select an Elastic IP to disassociate");
                return;
            }

            IpAllocation selected = selectedItems.get(0);
            if (selected.getAssociationId() == null) {
                ToastNotification.warning("Selected IP is not associated to any instance");
                return;
            }

            // Show professional dark-themed Disassociate dialog
            ElasticIPDisassociateDialog dialog = new ElasticIPDisassociateDialog(
                    root.getScene().getWindow(),
                    selected,
                    this::createActiveClientFactory,
                    () -> {
                        // Refresh after successful disassociation
                        Timeline autoRefresh = new Timeline(new KeyFrame(Duration.seconds(1), ev -> refreshAction.run()));
                        autoRefresh.play();
                    }
            );
            dialog.showAndWait();
        };

        disassociateBtn.setOnAction(e -> disassociateAction.run());
        disassociateMenuItem.setOnAction(e -> disassociateAction.run());

        // Set PTR action
        setPtrBtn.setOnAction(e -> {
            List<IpAllocation> selectedIps = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (selectedIps.isEmpty()) {
                return;
            }
            showSetPtrDialog(selectedIps, refreshAction);
        });

        // Copy IPs & PTR action - copy all selected IPs with their PTR records
        copyIpsPtrBtn.setOnAction(e -> {
            List<IpAllocation> selectedIps = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (selectedIps.isEmpty()) {
                // If no selection, copy all visible IPs
                selectedIps = new ArrayList<>(filteredElasticIps);
            }
            if (selectedIps.isEmpty()) {
                ToastNotification.warning("No Elastic IPs to copy");
                return;
            }
            copyElasticIpsWithPtr(selectedIps);
        });

        // Reset PTR action - bulk reset PTR for selected IPs
        resetPtrBtn.setOnAction(e -> {
            List<IpAllocation> selectedIps = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (selectedIps.isEmpty()) {
                ToastNotification.warning("No IPs selected");
                return;
            }
            resetPtrForSelectedIps(selectedIps, statusLabel, refreshAction);
        });

        // Context menu PTR actions (need refreshAction)
        ctxSetPtr.setOnAction(e -> {
            List<IpAllocation> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (!selected.isEmpty()) showSetPtrDialog(selected, refreshAction);
        });
        ctxResetPtr.setOnAction(e -> {
            List<IpAllocation> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (!selected.isEmpty()) resetPtrForSelectedIps(selected, statusLabel, refreshAction);
        });

        // === Multi-Select Summary Bar (floating pill style) ===
        HBox selectionBar = new HBox(12);
        selectionBar.setAlignment(Pos.CENTER_LEFT);
        selectionBar.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-background-radius: 12; " +
            "-fx-padding: 8 20; -fx-effect: " + AppTheme.SHADOW_MD + ";");
        selectionBar.setVisible(false);
        selectionBar.setManaged(false);

        Label selCountLabel = new Label();
        selCountLabel.setStyle("-fx-text-fill: white; -fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600;");
        Region selSpacer = new Region();
        HBox.setHgrow(selSpacer, Priority.ALWAYS);

        String ghostBtnStyle = "-fx-background-color: rgba(255,255,255,0.2); -fx-text-fill: white; " +
            "-fx-background-radius: 8; -fx-padding: 4 12; -fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-cursor: hand;";

        Button selPtrBtn = new Button("Set PTR");
        selPtrBtn.setStyle(ghostBtnStyle);
        selPtrBtn.setOnAction(ev -> {
            List<IpAllocation> sel = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (!sel.isEmpty()) showSetPtrDialog(sel, refreshAction);
        });

        Button selCopyBtn = new Button("Copy IPs");
        selCopyBtn.setStyle(ghostBtnStyle);
        selCopyBtn.setOnAction(ev -> {
            List<IpAllocation> sel = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (!sel.isEmpty()) copyElasticIpsWithPtr(sel);
        });

        Button selClearBtn = new Button("Clear");
        selClearBtn.setStyle("-fx-background-color: rgba(255,255,255,0.1); -fx-text-fill: rgba(255,255,255,0.8); " +
            "-fx-background-radius: 8; -fx-padding: 4 12; -fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-cursor: hand;");
        selClearBtn.setOnAction(ev -> table.getSelectionModel().clearSelection());

        selectionBar.getChildren().addAll(selCountLabel, selSpacer, selPtrBtn, selCopyBtn, selClearBtn);

        table.getSelectionModel().getSelectedItems().addListener(
            (javafx.collections.ListChangeListener<IpAllocation>) c -> {
                int selCount = table.getSelectionModel().getSelectedItems().size();
                if (selCount > 1) {
                    selCountLabel.setText(selCount + " IPs selected");
                    selectionBar.setVisible(true);
                    selectionBar.setManaged(true);
                } else {
                    selectionBar.setVisible(false);
                    selectionBar.setManaged(false);
                }
            }
        );

        // Row count footer
        Label eipRowCountLabel = new Label();
        eipRowCountLabel.getStyleClass().add("label-helper");
        eipRowCountLabel.setStyle("-fx-padding: 4 8;");
        table.getItems().addListener((javafx.collections.ListChangeListener<? super IpAllocation>) c -> {
            int total = cachedElasticIps.size();
            int showing = table.getItems().size();
            eipRowCountLabel.setText(showing == total ? total + " items" : "Showing " + showing + " of " + total);
        });
        eipRowCountLabel.setText(table.getItems().size() + " items");

        // Enhanced table toolbar (column toggle + CSV export)
        HBox eipEnhancerBar = new TableViewEnhancer<>(table).buildCompactToolbar();

        view.getChildren().addAll(titleBox, eipChipsBar, searchBar, statusLabel, selectionBar, actionBar, eipEnhancerBar, table, eipRowCountLabel);

        // Staggered entrance
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(50, titleBox, searchBar, actionBar, table).play();

        return view;
    }

    private void verifyFcrDns(IpAllocation ip) {
        CompletableFuture.runAsync(() -> {
            com.agency.mtacontrol.service.dns.EmailDeliverabilityService svc = new com.agency.mtacontrol.service.dns.EmailDeliverabilityService();
            com.agency.mtacontrol.service.dns.EmailDeliverabilityService.FCrDNSResult result = svc.checkFCrDNS(ip.getPublicIp());
            Platform.runLater(() -> {
                String status = result.getStatus();
                String msg = ip.getPublicIp() + " \u2192 " + (result.ptrHostname != null ? result.ptrHostname : "no PTR") + " \u2192 " + status;
                if ("CONFIRMED".equals(status)) {
                    ToastNotification.success("FCrDNS: " + msg);
                } else if ("NO_PTR".equals(status)) {
                    ToastNotification.warning("FCrDNS: No PTR record set");
                } else {
                    ToastNotification.error("FCrDNS Mismatch: " + msg);
                }
            });
        });
    }

    /**
     * Build the AWS Spot Instances view.
     */
    private Pane buildAwsSpotInstancesView() {
        VBox view = new VBox(12);

        Label title = new Label("AWS Spot Instances");
        title.getStyleClass().add("page-title");

        Label countLabel = new Label("(" + cachedSpotInstances.size() + ")");
        countLabel.getStyleClass().add("page-count");

        Label filteredLabel = new Label();
        filteredLabel.getStyleClass().add("label-body");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(filteredLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.TERTIARY);
        filteredLabel.setVisible(false);
        filteredLabel.setManaged(false);

        HBox titleBox = new HBox(8, title, countLabel, filteredLabel);
        titleBox.setAlignment(Pos.CENTER_LEFT);

        // Status message for when no session
        Label statusLabel = new Label();
        statusLabel.setWrapText(true);
        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.WARNING);
        statusLabel.setVisible(false);
        statusLabel.setManaged(false);

        // Search/Filter bar
        SearchFilterBar<com.agency.mtacontrol.model.SpotInstance> searchBar = new SearchFilterBar<>();
        searchBar.addFilterAttribute("Request ID", com.agency.mtacontrol.model.SpotInstance::getSpotInstanceRequestId);
        searchBar.addFilterAttribute("Instance ID", com.agency.mtacontrol.model.SpotInstance::getInstanceId);
        searchBar.addFilterAttribute("Instance Type", com.agency.mtacontrol.model.SpotInstance::getInstanceType);
        searchBar.addFilterAttribute("State", com.agency.mtacontrol.model.SpotInstance::getState);
        searchBar.addFilterAttribute("Status", com.agency.mtacontrol.model.SpotInstance::getStatus);

        // Table
        TableView<com.agency.mtacontrol.model.SpotInstance> table = new TableView<>();
        table.setPlaceholder(new EmptyState("No Spot Instance Requests",
            "No spot instance requests found in this region.",
            FontAwesomeSolid.BOLT).compact());
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        VBox.setVgrow(table, Priority.ALWAYS);

        // Checkbox column
        TableColumn<com.agency.mtacontrol.model.SpotInstance, Boolean> checkCol = new TableColumn<>("");
        checkCol.setPrefWidth(40);
        checkCol.setMaxWidth(40);
        checkCol.setMinWidth(40);
        checkCol.setResizable(false);

        CheckBox selectAllCheckbox = new CheckBox();
        checkCol.setGraphic(selectAllCheckbox);

        selectAllCheckbox.setOnAction(e -> {
            if (selectAllCheckbox.isSelected()) {
                table.getSelectionModel().selectAll();
            } else {
                table.getSelectionModel().clearSelection();
            }
        });

        checkCol.setCellFactory(col -> new TableCell<>() {
            private final CheckBox checkBox = new CheckBox();

            {
                checkBox.setOnAction(e -> {
                    com.agency.mtacontrol.model.SpotInstance item = getTableRow().getItem();
                    if (item != null) {
                        if (checkBox.isSelected()) {
                            table.getSelectionModel().select(getIndex());
                        } else {
                            table.getSelectionModel().clearSelection(getIndex());
                        }
                    }
                });
            }

            @Override
            protected void updateItem(Boolean item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    checkBox.setSelected(table.getSelectionModel().getSelectedItems().contains(getTableRow().getItem()));
                    setGraphic(checkBox);
                }
            }
        });

        // Update checkboxes when selection changes
        table.getSelectionModel().getSelectedItems().addListener((javafx.collections.ListChangeListener<com.agency.mtacontrol.model.SpotInstance>) c -> {
            int selectedCount = table.getSelectionModel().getSelectedItems().size();
            int totalCount = filteredSpotInstances.size();
            selectAllCheckbox.setSelected(selectedCount > 0 && selectedCount == totalCount);
            selectAllCheckbox.setIndeterminate(selectedCount > 0 && selectedCount < totalCount);
            table.refresh();
        });

        TableColumn<com.agency.mtacontrol.model.SpotInstance, String> requestIdCol = new TableColumn<>("Request ID");
        requestIdCol.setPrefWidth(180);
        requestIdCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
            data.getValue().getSpotInstanceRequestId() != null ? data.getValue().getSpotInstanceRequestId() : "-"
        ));

        // New Type column — Fleet vs Instance, with icon. Drives quick visual triage.
        TableColumn<com.agency.mtacontrol.model.SpotInstance, com.agency.mtacontrol.model.SpotInstance> reqTypeCol =
                new TableColumn<>("Type");
        reqTypeCol.setPrefWidth(100);
        reqTypeCol.setCellValueFactory(data -> new javafx.beans.property.SimpleObjectProperty<>(data.getValue()));
        reqTypeCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(com.agency.mtacontrol.model.SpotInstance item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); setText(null); return; }
                boolean fleet = isSpotFleetRow(item);
                FontIcon ico = new FontIcon(fleet ? FontAwesomeSolid.LAYER_GROUP : FontAwesomeSolid.SERVER);
                ico.setIconSize(12);
                ico.setIconColor(javafx.scene.paint.Color.web(fleet ? AppTheme.PRIMARY : AppTheme.NEUTRAL));
                Label l = new Label(fleet ? "Fleet" : "Instance", ico);
                l.setGraphicTextGap(6);
                l.setStyle("-fx-font-size: 12px; -fx-font-weight: 600;");
                setGraphic(l);
                setText(null);
            }
        });

        TableColumn<com.agency.mtacontrol.model.SpotInstance, String> instanceIdCol = new TableColumn<>("Instance ID");
        instanceIdCol.setPrefWidth(170);
        instanceIdCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
            data.getValue().getInstanceId() != null ? data.getValue().getInstanceId() : "-"
        ));
        // Truncated cells get a tooltip with the full value.
        instanceIdCol.setCellFactory(col -> truncatableCell());

        TableColumn<com.agency.mtacontrol.model.SpotInstance, String> typeCol = new TableColumn<>("Instance Type");
        typeCol.setPrefWidth(110);
        typeCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
            data.getValue().getInstanceType() != null ? data.getValue().getInstanceType() : "-"
        ));

        TableColumn<com.agency.mtacontrol.model.SpotInstance, String> stateCol = new TableColumn<>("State");
        stateCol.setPrefWidth(120);
        stateCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
            data.getValue().getState() != null ? data.getValue().getState() : "-"
        ));
        stateCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String state, boolean empty) {
                super.updateItem(state, empty);
                if (empty || state == null) { setGraphic(null); setText(null); return; }
                Label badge = new Label(state);
                badge.setStyle(getStateStyle(state));
                setGraphic(badge);
                setText(null);
            }
        });

        TableColumn<com.agency.mtacontrol.model.SpotInstance, String> statusCol = new TableColumn<>("Status");
        statusCol.setPrefWidth(200);
        statusCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
            data.getValue().getStatus() != null ? data.getValue().getStatus() : "-"
        ));
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String status, boolean empty) {
                super.updateItem(status, empty);
                if (empty || status == null || "-".equals(status)) {
                    setGraphic(null); setText(status); return;
                }
                Label badge = new Label(status);
                badge.setStyle(getSpotStatusStyle(status));
                // Tooltip: status + AWS termination reason (when available).
                // This is how users will see exactly why an instance died after
                // a fleet was cancelled — instead of just the generic
                // "instance-terminated-by-..." string.
                com.agency.mtacontrol.model.SpotInstance row =
                        getTableRow() == null ? null : getTableRow().getItem();
                String tip = status;
                if (row != null && row.getTerminationReason() != null && !row.getTerminationReason().isBlank()) {
                    tip = status + "\n\nAWS termination reason:\n" + row.getTerminationReason();
                }
                Tooltip t = new Tooltip(tip);
                t.setMaxWidth(520);
                t.setWrapText(true);
                setTooltip(t);
                setGraphic(badge);
                setText(null);
            }
        });

        TableColumn<com.agency.mtacontrol.model.SpotInstance, String> priceCol = new TableColumn<>("Spot Price");
        priceCol.setPrefWidth(100);
        priceCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
            data.getValue().getSpotPrice() != null ? "$" + data.getValue().getSpotPrice() + "/hr" : "-"
        ));

        TableColumn<com.agency.mtacontrol.model.SpotInstance, String> maxPriceCol = new TableColumn<>("Max Price");
        maxPriceCol.setPrefWidth(100);
        maxPriceCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
            data.getValue().getMaxPrice() != null ? "$" + data.getValue().getMaxPrice() + "/hr" : "-"
        ));

        TableColumn<com.agency.mtacontrol.model.SpotInstance, String> createdCol = new TableColumn<>("Created");
        createdCol.setPrefWidth(150);
        createdCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
            data.getValue().getCreateTime() != null ?
            data.getValue().getCreateTime().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) : "-"
        ));

        TableColumn<com.agency.mtacontrol.model.SpotInstance, String> azCol = new TableColumn<>("AZ");
        azCol.setPrefWidth(120);
        azCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
            data.getValue().getAvailabilityZone() != null ? data.getValue().getAvailabilityZone() : "-"
        ));

        table.getColumns().addAll(checkCol, reqTypeCol, requestIdCol, instanceIdCol, typeCol, stateCol,
                                   statusCol, priceCol, maxPriceCol, createdCol, azCol);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        // Right-click context menu for quick actions on individual rows.
        ContextMenu spotCtxMenu = new ContextMenu();
        MenuItem ctxCopyReqId = new MenuItem("Copy Request ID");
        ctxCopyReqId.setGraphic(new FontIcon(FontAwesomeSolid.COPY));
        ctxCopyReqId.setOnAction(e -> {
            com.agency.mtacontrol.model.SpotInstance s = table.getSelectionModel().getSelectedItem();
            if (s != null && s.getSpotInstanceRequestId() != null) {
                copyToClipboard(s.getSpotInstanceRequestId());
                ToastNotification.info("Copied " + s.getSpotInstanceRequestId());
            }
        });
        MenuItem ctxCopyInstanceId = new MenuItem("Copy Instance ID");
        ctxCopyInstanceId.setGraphic(new FontIcon(FontAwesomeSolid.COPY));
        ctxCopyInstanceId.setOnAction(e -> {
            com.agency.mtacontrol.model.SpotInstance s = table.getSelectionModel().getSelectedItem();
            if (s != null && s.getInstanceId() != null && !"(fleet)".equals(s.getInstanceId())) {
                copyToClipboard(s.getInstanceId());
                ToastNotification.info("Copied " + s.getInstanceId());
            }
        });
        MenuItem ctxCopyAllIds = new MenuItem("Copy Selected IDs");
        ctxCopyAllIds.setGraphic(new FontIcon(FontAwesomeSolid.COPY));
        ctxCopyAllIds.setOnAction(e -> {
            String joined = table.getSelectionModel().getSelectedItems().stream()
                    .map(com.agency.mtacontrol.model.SpotInstance::getSpotInstanceRequestId)
                    .filter(java.util.Objects::nonNull)
                    .collect(java.util.stream.Collectors.joining("\n"));
            if (!joined.isEmpty()) {
                copyToClipboard(joined);
                ToastNotification.info("Copied " + (joined.split("\n").length) + " ID(s)");
            }
        });
        // "Show History" — opens the AWS event history for a fleet so users can
        // diagnose unexpected terminations without leaving the app.
        MenuItem ctxShowHistory = new MenuItem("Show Fleet History");
        ctxShowHistory.setGraphic(new FontIcon(FontAwesomeSolid.HISTORY));
        ctxShowHistory.setOnAction(e -> {
            com.agency.mtacontrol.model.SpotInstance row = table.getSelectionModel().getSelectedItem();
            if (row == null) return;
            String id = row.getSpotInstanceRequestId();
            if (id == null || !isSpotFleetRow(row)) {
                ToastNotification.info("History view is only available for Fleet (sfr-) rows");
                return;
            }
            com.agency.mtacontrol.ui.components.SpotFleetHistoryDialog dlg =
                    new com.agency.mtacontrol.ui.components.SpotFleetHistoryDialog(
                            createActiveClientFactory(), id,
                            table.getScene() != null ? table.getScene().getWindow() : null);
            dlg.show();
        });

        spotCtxMenu.getItems().addAll(
                ctxCopyReqId, ctxCopyInstanceId,
                new SeparatorMenuItem(), ctxShowHistory,
                new SeparatorMenuItem(), ctxCopyAllIds);
        spotCtxMenu.setOnShowing(e -> {
            int n = table.getSelectionModel().getSelectedItems().size();
            ctxCopyReqId.setVisible(n == 1);
            ctxCopyInstanceId.setVisible(n == 1);
            ctxShowHistory.setVisible(n == 1
                    && table.getSelectionModel().getSelectedItem() != null
                    && isSpotFleetRow(table.getSelectionModel().getSelectedItem()));
            ctxCopyAllIds.setVisible(n >= 2);
        });
        table.setContextMenu(spotCtxMenu);

        // Toolbar
        HBox toolbar = new HBox(8);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setStyle("-fx-padding: 8 0;");

        Button refreshBtn = new Button("Refresh");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        refreshIcon.setIconSize(14);
        refreshBtn.setGraphic(refreshIcon);
        refreshBtn.getStyleClass().add("button-secondary");

        Separator sep1 = new Separator(Orientation.VERTICAL);
        sep1.setPrefHeight(24);

        Button requestBtn = new Button("Request Spot");
        FontIcon requestIcon = new FontIcon(FontAwesomeSolid.PLUS);
        requestIcon.setIconSize(14);
        requestBtn.setGraphic(requestIcon);
        requestBtn.getStyleClass().add("button-primary");

        Button cancelBtn = new Button("Cancel Request");
        FontIcon cancelIcon = new FontIcon(FontAwesomeSolid.BAN);
        cancelIcon.setIconSize(14);
        cancelBtn.setGraphic(cancelIcon);
        cancelBtn.getStyleClass().add("button-danger");
        cancelBtn.setDisable(true);

        Separator sep2 = new Separator(Orientation.VERTICAL);
        sep2.setPrefHeight(24);

        Button copyBtn = new Button("Copy IDs");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(14);
        copyBtn.setGraphic(copyIcon);
        copyBtn.getStyleClass().add("button-secondary");
        copyBtn.setDisable(true);

        toolbar.getChildren().addAll(refreshBtn, sep1, requestBtn, cancelBtn, sep2, copyBtn);

        // Spot Fleet is admin-default; operators only see Request/Cancel
        // when admin has explicitly granted SPOT_FLEET_MANAGE on their
        // user profile. Sidebar nav is already gated upstream — this is
        // defense-in-depth for the action buttons themselves.
        PermissionGuard.bindVisible(requestBtn, Permission.SPOT_FLEET_MANAGE);
        PermissionGuard.bindVisible(cancelBtn, Permission.SPOT_FLEET_MANAGE);

        // Enable/disable buttons based on selection
        table.getSelectionModel().getSelectedItems().addListener((javafx.collections.ListChangeListener<com.agency.mtacontrol.model.SpotInstance>) c -> {
            boolean hasSelection = !table.getSelectionModel().getSelectedItems().isEmpty();
            copyBtn.setDisable(!hasSelection);

            // Cancel button: enabled only for open/active spot requests
            boolean canCancel = table.getSelectionModel().getSelectedItems().stream()
                .anyMatch(spot -> "open".equals(spot.getState()) || "active".equals(spot.getState()));
            cancelBtn.setDisable(!canCancel);
        });

        // Filter state — declared before refreshAction so the success handler can call applySpotFilter.
        // The chips UI is built later (after refreshAction); it just references these.
        final java.util.concurrent.atomic.AtomicReference<String> stateFilter =
                new java.util.concurrent.atomic.AtomicReference<>("all");
        final java.util.concurrent.atomic.AtomicReference<String> typeFilter =
                new java.util.concurrent.atomic.AtomicReference<>("all");

        Runnable applySpotFilter = () -> {
            String stf = stateFilter.get();
            String tyf = typeFilter.get();
            java.util.List<com.agency.mtacontrol.model.SpotInstance> filtered = cachedSpotInstances.stream()
                    .filter(s -> {
                        if ("all".equals(tyf)) return true;
                        boolean fleet = isSpotFleetRow(s);
                        return ("fleets".equals(tyf) && fleet) || ("instances".equals(tyf) && !fleet);
                    })
                    .filter(s -> {
                        if ("all".equals(stf)) return true;
                        String st = s.getState() == null ? "" : s.getState().toLowerCase();
                        String su = s.getStatus() == null ? "" : s.getStatus().toLowerCase();
                        return switch (stf) {
                            case "active" -> "active".equals(st);
                            case "pending" -> st.equals("open") || st.equals("submitted") || su.startsWith("pending");
                            case "cancelled" -> st.equals("cancelled") || st.startsWith("cancelled_") || st.equals("closed");
                            case "terminated" -> su.startsWith("instance-terminated");
                            default -> true;
                        };
                    })
                    .collect(java.util.stream.Collectors.toList());
            filteredSpotInstances.setAll(filtered);
        };

        // Wire actions
        Runnable refreshAction = () -> {
            if (!hasActiveAwsSession()) {
                Platform.runLater(() -> {
                    statusLabel.setText("No active AWS session. Connect to AWS first.");
                    statusLabel.setVisible(true);
                    statusLabel.setManaged(true);
                });
                return;
            }

            javafx.concurrent.Task<List<com.agency.mtacontrol.model.SpotInstance>> task = new javafx.concurrent.Task<>() {
                @Override
                protected List<com.agency.mtacontrol.model.SpotInstance> call() throws Exception {
                    AWSClientFactory factory = createActiveClientFactory();
                    com.agency.mtacontrol.service.cloud.SpotInstanceService service =
                        new com.agency.mtacontrol.service.cloud.SpotInstanceService(factory.createEc2Client());
                    // Show fleets (sfr-) AND standalone instance requests (sir-) in
                    // one table — matches the AWS Console "Spot Requests" page.
                    return service.describeAllSpotRequests();
                }
            };

            task.setOnSucceeded(event -> {
                cachedSpotInstances.setAll(task.getValue());
                applySpotFilter.run();
                table.setItems(filteredSpotInstances);
                // Breakdown count: total · fleets · active · terminated.
                long total = cachedSpotInstances.size();
                long fleets = cachedSpotInstances.stream().filter(MainController::isSpotFleetRow).count();
                long active = cachedSpotInstances.stream()
                        .filter(s -> "active".equalsIgnoreCase(s.getState())).count();
                long terminated = cachedSpotInstances.stream()
                        .filter(s -> s.getStatus() != null && s.getStatus().toLowerCase().startsWith("instance-terminated"))
                        .count();
                countLabel.setText("(" + total + ": " + fleets + " fleets · " + active + " active · " + terminated + " terminated)");
                statusLabel.setVisible(false);
                statusLabel.setManaged(false);

                // Async enrich: fetch AWS termination reasons for the recently-
                // terminated sir-* rows and write them onto each SpotInstance
                // so the Status column tooltip surfaces "why did this die".
                fetchAndAttachTerminationReasons(cachedSpotInstances, table);
            });

            task.setOnFailed(event -> {
                Throwable ex = task.getException();
                statusLabel.setText("Failed to load spot instances: " + (ex != null ? ex.getMessage() : "Unknown error"));
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);
            });

            backgroundExecutor.submit(task);
        };

        refreshBtn.setOnAction(e -> refreshAction.run());

        requestBtn.setOnAction(e -> {
            if (!hasActiveAwsSession()) {
                ToastNotification.warning("No active AWS session. Connect to AWS first.");
                return;
            }

            try {
                AWSClientFactory factory = createActiveClientFactory();
                javafx.stage.Window owner = requestBtn.getScene() != null ? requestBtn.getScene().getWindow() : null;
                RequestSpotInstanceDialog dialog = new RequestSpotInstanceDialog(factory, vaultService, owner);
                log.info("Opening spot request dialog");
                dialog.showAndWait();
                log.info("Spot request dialog closed");

                // Get result directly from dialog (bypasses JavaFX Optional mechanism)
                com.agency.mtacontrol.service.cloud.SpotInstanceService.SpotRequestConfig config = dialog.getResultConfig();
                if (config == null) {
                    log.info("Spot request cancelled by user");
                    return;
                }

                log.info("Spot request config received: type={}, count={}, ami={}, role={}",
                        config.getInstanceType(), config.getInstanceCount(), config.getAmiId(), config.getIamFleetRole());

                // Last-chance default for IAM Fleet Role ARN. Three-tier resolution:
                //   1. dialog already filled it (typed override)
                //   2. active CloudAccount knows its accountId (from when the
                //      session was started)
                //   3. SYNC STS GetCallerIdentity at submit-time — guaranteed
                //      to give us an account ID if the role can call STS at all
                if (config.getIamFleetRole() == null || config.getIamFleetRole().isBlank()) {
                    String accountId = null;
                    com.agency.mtacontrol.service.cloud.CloudAccountRegistry registry =
                            com.agency.mtacontrol.service.cloud.CloudAccountRegistry.getInstance();
                    com.agency.mtacontrol.service.cloud.CloudAccount active =
                            registry != null ? registry.getActiveAccount() : null;
                    if (active != null && active.getAccountId() != null && !active.getAccountId().isBlank()) {
                        accountId = active.getAccountId();
                    } else {
                        // Fall back to a synchronous STS call. If this fails the
                        // service will throw the clean "ARN required" error and
                        // we let that surface — same as before.
                        try (software.amazon.awssdk.services.sts.StsClient sts = factory.createStsClient()) {
                            accountId = sts.getCallerIdentity().account();
                            log.info("IAM Fleet Role ARN: account ID resolved via STS GetCallerIdentity: {}", accountId);
                        } catch (Exception stsEx) {
                            log.warn("Could not resolve account ID via STS — caller will hit ARN-required error: {}",
                                    stsEx.getMessage());
                        }
                    }
                    if (accountId != null && !accountId.isBlank()) {
                        String fallbackArn = "arn:aws:iam::" + accountId
                                + ":role/aws-ec2-spot-fleet-tagging-role";
                        config.setIamFleetRole(fallbackArn);
                        log.info("IAM Fleet Role ARN resolved: {}", fallbackArn);
                    }
                }

                // Show progress toast
                ToastNotification.info("Submitting spot fleet request to AWS...");

                // Capture the requesting user up-front (FX thread) so the
                // background task can stamp the audit tag without touching
                // UserSession from the worker.
                final String creator;
                {
                    String u = null;
                    try { u = com.agency.mtacontrol.security.UserSession.getInstance().getUsername(); }
                    catch (Exception ignored) { /* headless / pre-login */ }
                    creator = u;
                }
                javafx.concurrent.Task<String> requestTask = new javafx.concurrent.Task<>() {
                    @Override
                    protected String call() throws Exception {
                        com.agency.mtacontrol.service.cloud.SpotInstanceService service =
                            new com.agency.mtacontrol.service.cloud.SpotInstanceService(factory.createEc2Client());
                        // Spot Fleet API (multi-AZ, supports MAINTAIN type, IAM-fleet-role
                        // protected). Replaces the legacy single-request path. Whitelist
                        // of allowed instance types is enforced inside the service so a
                        // future CLI/REST surface can't bypass the dialog cap.
                        return service.requestSpotFleet(config, creator);
                    }
                };

                requestTask.setOnSucceeded(event -> {
                    Platform.runLater(() -> {
                        String requestId = requestTask.getValue();
                        log.info("Spot fleet request created: {}", requestId);
                        ToastNotification.success("Spot fleet request created!\nRequest ID: " + requestId +
                            "\nRequested " + config.getInstanceCount() + " instance(s) of type " + config.getInstanceType());
                        refreshAction.run();
                    });
                });

                requestTask.setOnFailed(event -> {
                    Throwable ex = requestTask.getException();
                    Platform.runLater(() -> {
                        String errorMsg = ex != null ? ex.getMessage() : "Unknown error";
                        log.error("Spot fleet request failed: {}", errorMsg, ex);

                        // Show detailed error dialog
                        Alert errorAlert = new Alert(Alert.AlertType.ERROR);
                        errorAlert.setTitle("Spot Fleet Request Failed");
                        errorAlert.setHeaderText("Failed to create spot fleet request");
                        String details = errorMsg;
                        if (ex != null && ex.getCause() != null) {
                            details += "\n\nCause: " + ex.getCause().getMessage();
                        }
                        if (errorMsg.contains("Role") || errorMsg.contains("role") || errorMsg.contains("iam")) {
                            details += "\n\nHint: Make sure the IAM fleet role exists and has the correct permissions.\n" +
                                "Required role: aws-ec2-spot-fleet-tagging-role\n" +
                                "See: https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/spot-fleet-requests.html";
                        }
                        errorAlert.setContentText(details);
                        errorAlert.showAndWait();
                    });
                });

                backgroundExecutor.submit(requestTask);
            } catch (Exception ex) {
                log.error("Failed to open spot request dialog", ex);
                ToastNotification.error("Failed to open spot request dialog: " + ex.getMessage());
            }
        });

        copyBtn.setOnAction(e -> {
            List<String> ids = table.getSelectionModel().getSelectedItems().stream()
                .map(spot -> spot.getSpotInstanceRequestId() != null ? spot.getSpotInstanceRequestId() : "")
                .filter(id -> !id.isEmpty())
                .collect(java.util.stream.Collectors.toList());

            if (!ids.isEmpty()) {
                javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
                content.putString(String.join("\n", ids));
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
                ToastNotification.success("Copied " + ids.size() + " spot request ID(s) to clipboard");
            }
        });

        cancelBtn.setOnAction(e -> {
            List<com.agency.mtacontrol.model.SpotInstance> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (selected.isEmpty()) return;

            // Filter for cancellable requests (open/active). Map id → underlying instance id
            // so the service can also terminate instances backing sir- entries (matches the
            // "delete everything" semantic of fleet cancel).
            java.util.Map<String, String> reqToInstance = new java.util.HashMap<>();
            List<String> cancellableRequestIds = new ArrayList<>();
            for (com.agency.mtacontrol.model.SpotInstance spot : selected) {
                if (!"open".equals(spot.getState()) && !"active".equals(spot.getState())) continue;
                String id = spot.getSpotInstanceRequestId();
                if (id == null || id.isEmpty()) continue;
                cancellableRequestIds.add(id);
                if (spot.getInstanceId() != null) {
                    reqToInstance.put(id, spot.getInstanceId());
                }
            }

            if (cancellableRequestIds.isEmpty()) {
                ToastNotification.warning("No cancellable spot requests selected");
                return;
            }

            // Split for clearer confirmation copy
            long fleetCount = cancellableRequestIds.stream()
                    .filter(id -> id.startsWith("sfr-") || id.startsWith("fleet-")).count();
            long sirCount = cancellableRequestIds.stream().filter(id -> id.startsWith("sir-")).count();

            String requestNames = cancellableRequestIds.stream()
                .limit(3)
                .collect(java.util.stream.Collectors.joining(", "));
            if (cancellableRequestIds.size() > 3) {
                requestNames += "...";
            }

            StringBuilder summary = new StringBuilder("Selected: ");
            if (fleetCount > 0) summary.append(fleetCount).append(" fleet");
            if (fleetCount > 0 && sirCount > 0) summary.append(", ");
            if (sirCount > 0) summary.append(sirCount).append(" instance request");
            summary.append("\nIDs: ").append(requestNames);

            // Typed-confirmation dialog — user must type the word CANCEL to enable
            // the destructive button. Prevents accidental clicks from nuking a
            // running fleet (the specific bug we saw: instances terminating 1m46s
            // after launch because someone hit Cancel without realizing the impact).
            boolean confirmed = showTypedCancelConfirmation(
                    cancellableRequestIds.size(),
                    (int) fleetCount,
                    (int) sirCount,
                    requestNames,
                    summary.toString());
            // The wrapping ifPresent block expected an Optional<Boolean>;
            // simulate the same flow with a single-shot lambda call.
            java.util.Optional.of(confirmed).ifPresent(confirmedOpt -> {
                if (confirmedOpt) {
                    javafx.concurrent.Task<com.agency.mtacontrol.service.cloud.SpotInstanceService.CancelResult> cancelTask =
                            new javafx.concurrent.Task<>() {
                        @Override
                        protected com.agency.mtacontrol.service.cloud.SpotInstanceService.CancelResult call() {
                            AWSClientFactory factory = createActiveClientFactory();
                            com.agency.mtacontrol.service.cloud.SpotInstanceService service =
                                new com.agency.mtacontrol.service.cloud.SpotInstanceService(factory.createEc2Client());
                            return service.cancelSpotRequests(cancellableRequestIds, reqToInstance::get);
                        }
                    };

                    cancelTask.setOnSucceeded(event -> {
                        com.agency.mtacontrol.service.cloud.SpotInstanceService.CancelResult res = cancelTask.getValue();
                        Platform.runLater(() -> {
                            StringBuilder msg = new StringBuilder();
                            if (res.fleetsCancelled > 0) msg.append("Cancelled ").append(res.fleetsCancelled).append(" fleet");
                            if (res.fleetsCancelled > 0 && res.sirsCancelled > 0) msg.append(", ");
                            if (res.sirsCancelled > 0) msg.append("Cancelled ").append(res.sirsCancelled).append(" instance request");
                            if (res.instancesTerminated > 0) msg.append(", terminated ").append(res.instancesTerminated).append(" instance(s)");
                            if (res.isFullSuccess()) {
                                ToastNotification.success(msg.length() > 0 ? msg.toString() : "Done");
                            } else if (res.totalCancelled() > 0) {
                                ToastNotification.warning(msg + " — partial errors: " + String.join("; ", res.errors));
                            } else {
                                ToastNotification.error("Failed: " + String.join("; ", res.errors));
                            }
                            refreshAction.run();
                        });
                    });

                    cancelTask.setOnFailed(event -> {
                        Throwable ex = cancelTask.getException();
                        Platform.runLater(() -> {
                            ToastNotification.error("Failed to cancel spot requests: " +
                                (ex != null ? ex.getMessage() : "Unknown error"));
                            log.error("Spot request cancellation failed", ex);
                        });
                    });

                    backgroundExecutor.submit(cancelTask);
                }
            });
        });

        table.setItems(filteredSpotInstances);
        searchBar.setItems(cachedSpotInstances, filteredSpotInstances);

        // Update filtered label when filtered list changes
        filteredSpotInstances.addListener((javafx.collections.ListChangeListener<com.agency.mtacontrol.model.SpotInstance>) c -> {
            if (filteredSpotInstances.size() < cachedSpotInstances.size()) {
                filteredLabel.setText("(filtered: " + filteredSpotInstances.size() + ")");
                filteredLabel.setVisible(true);
                filteredLabel.setManaged(true);
            } else {
                filteredLabel.setVisible(false);
                filteredLabel.setManaged(false);
            }
        });

        // Filter chips bar — toggle groups for state + type. The Runnable
        // applySpotFilter and AtomicReference holders are declared earlier
        // (before refreshAction) so the data-load success handler can call them.
        ToggleGroup stateGroup = new ToggleGroup();
        ToggleGroup typeGroup = new ToggleGroup();
        HBox chipsBar = new HBox(8);
        chipsBar.setAlignment(Pos.CENTER_LEFT);
        chipsBar.getChildren().addAll(
                buildSpotFilterChip("All states", "all", stateGroup, stateFilter, applySpotFilter, true),
                buildSpotFilterChip("Active", "active", stateGroup, stateFilter, applySpotFilter, false),
                buildSpotFilterChip("Pending", "pending", stateGroup, stateFilter, applySpotFilter, false),
                buildSpotFilterChip("Cancelled", "cancelled", stateGroup, stateFilter, applySpotFilter, false),
                buildSpotFilterChip("Terminated", "terminated", stateGroup, stateFilter, applySpotFilter, false),
                createToolbarSeparator(),
                buildSpotFilterChip("All types", "all", typeGroup, typeFilter, applySpotFilter, true),
                buildSpotFilterChip("Fleets", "fleets", typeGroup, typeFilter, applySpotFilter, false),
                buildSpotFilterChip("Instances", "instances", typeGroup, typeFilter, applySpotFilter, false));

        view.getChildren().addAll(titleBox, statusLabel, chipsBar, searchBar, toolbar, table);
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(50, titleBox, chipsBar, searchBar, toolbar, table).play();

        // Initial load
        refreshAction.run();

        return view;
    }

    /** Build one chip in the spot-requests filter row. Toggle group makes it mutually exclusive. */
    private ToggleButton buildSpotFilterChip(String label, String value, ToggleGroup group,
                                              java.util.concurrent.atomic.AtomicReference<String> ref,
                                              Runnable applyFilter, boolean selected) {
        ToggleButton b = new ToggleButton(label);
        b.setToggleGroup(group);
        b.setSelected(selected);
        b.getStyleClass().addAll("button", "button-toolbar");
        b.setStyle("-fx-padding: 4 12; -fx-background-radius: 14; -fx-border-radius: 14; -fx-font-size: 12px;");
        b.setOnAction(e -> {
            // Don't allow deselecting — clicking the active chip should keep it active.
            if (!b.isSelected()) { b.setSelected(true); return; }
            ref.set(value);
            applyFilter.run();
        });
        return b;
    }

    private String getStateStyle(String state) {
        // Fix: previous version used textTertiary on NEUTRAL_LIGHT → invisible
        // gray-on-gray for "cancelled"/"closed". Now: explicit dark text on every
        // background, plus mapping for AWS Spot Fleet states (submitted, modifying,
        // cancelled_terminating, cancelled_running) that AWS Console actually returns.
        if (state == null || state.isBlank()) {
            return "-fx-padding: 3 10; -fx-background-radius: 10; -fx-font-size: 11px; "
                    + "-fx-background-color: " + AppTheme.NEUTRAL_LIGHT
                    + "; -fx-text-fill: " + AppTheme.textSecondary() + "; -fx-font-weight: 600;";
        }

        String s = state.toLowerCase();
        String bgColor;
        String textColor;
        if (s.equals("active") || s.equals("fulfilled")) {
            bgColor = AppTheme.SUCCESS_BG;
            textColor = AppTheme.SUCCESS_DARK;
        } else if (s.equals("open") || s.equals("submitted") || s.startsWith("pending")) {
            bgColor = AppTheme.INFO_BG;
            textColor = AppTheme.PRIMARY;
        } else if (s.equals("modifying")) {
            bgColor = AppTheme.WARNING_BG;
            textColor = AppTheme.WARNING_DARK;
        } else if (s.equals("failed")) {
            bgColor = AppTheme.DANGER_BG;
            textColor = AppTheme.DANGER_DARK;
        } else if (s.equals("closed") || s.equals("cancelled") || s.startsWith("cancelled_")) {
            // Use a darker neutral so the text is legible on the chip.
            bgColor = "#E5E7EB";  // slate-200-ish
            textColor = "#374151"; // slate-700-ish
        } else {
            bgColor = AppTheme.WARNING_BG;
            textColor = AppTheme.WARNING_DARK;
        }

        return String.format(
            "-fx-padding: 3 10; -fx-background-radius: 10; -fx-font-size: 11px; "
                + "-fx-background-color: %s; -fx-text-fill: %s; -fx-font-weight: 600;",
            bgColor, textColor
        );
    }

    /** Color-coded badge style for spot status values (fulfilled / pending-* / instance-terminated-* / etc.). */
    private String getSpotStatusStyle(String status) {
        if (status == null || status.isBlank()) {
            return "-fx-padding: 3 10; -fx-background-radius: 10; -fx-font-size: 11px; "
                    + "-fx-background-color: " + AppTheme.NEUTRAL_LIGHT
                    + "; -fx-text-fill: " + AppTheme.textSecondary() + ";";
        }
        String s = status.toLowerCase();
        String bg, fg;
        if (s.equals("fulfilled")) { bg = AppTheme.SUCCESS_BG; fg = AppTheme.SUCCESS_DARK; }
        else if (s.startsWith("pending")) { bg = AppTheme.INFO_BG; fg = AppTheme.PRIMARY; }
        else if (s.startsWith("instance-terminated") || s.equals("instance-stopped-by-user")
                || s.equals("request-canceled-and-instance-running")) { bg = "#E5E7EB"; fg = "#374151"; }
        else if (s.contains("error") || s.contains("failed") || s.contains("not-fulfillable")) {
            bg = AppTheme.DANGER_BG; fg = AppTheme.DANGER_DARK;
        } else { bg = AppTheme.WARNING_BG; fg = AppTheme.WARNING_DARK; }
        return String.format(
            "-fx-padding: 3 10; -fx-background-radius: 10; -fx-font-size: 11px; "
                + "-fx-background-color: %s; -fx-text-fill: %s; -fx-font-weight: 600;",
            bg, fg
        );
    }

    /** True if this row represents a Spot Fleet (sfr-/fleet-) parent, false for sir- children. */
    private static boolean isSpotFleetRow(com.agency.mtacontrol.model.SpotInstance row) {
        String id = row.getSpotInstanceRequestId();
        return id != null && (id.startsWith("sfr-") || id.startsWith("fleet-"));
    }

    /**
     * Typed-confirmation modal for Cancel Spot Request(s). The destructive
     * "Cancel & Terminate" button is disabled until the user types exactly
     * "CANCEL" — prevents accidental clicks that would nuke a running fleet
     * along with all its instances. Returns true if the user typed CANCEL and
     * clicked through, false otherwise.
     */
    private boolean showTypedCancelConfirmation(int totalRequests, int fleetCount, int sirCount,
                                                 String idsPreview, String summary) {
        javafx.scene.control.Dialog<Boolean> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Cancel & Terminate Spot Requests");
        dialog.initOwner(root != null && root.getScene() != null ? root.getScene().getWindow() : null);

        javafx.scene.control.DialogPane pane = dialog.getDialogPane();
        pane.setPrefWidth(540);
        pane.getStyleClass().add("bg-surface");

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        org.kordamp.ikonli.javafx.FontIcon icon = new org.kordamp.ikonli.javafx.FontIcon(
                org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        icon.setIconSize(18);
        icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.DANGER));
        Label title = new Label("Cancel & Terminate " + totalRequests + " Spot Request(s)");
        title.setStyle("-fx-font-size: 15px; -fx-font-weight: 700;");
        HBox titleRow = new HBox(10, icon, title);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label warning = new Label("This will cancel the request(s) and TERMINATE all associated EC2 instance(s). "
                + "This action cannot be undone.");
        warning.setWrapText(true);
        warning.setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: 600;");

        Label summaryLabel = new Label(summary);
        summaryLabel.setWrapText(true);
        summaryLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary()
                + "; -fx-padding: 8 12; -fx-background-color: " + AppTheme.bgSecondary()
                + "; -fx-background-radius: 6;");

        Label typePrompt = new Label("Type the word CANCEL to confirm");
        typePrompt.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        javafx.scene.control.TextField confirmField = new javafx.scene.control.TextField();
        confirmField.setPromptText("CANCEL");
        confirmField.setStyle("-fx-font-family: monospace;");

        content.getChildren().addAll(titleRow, warning, summaryLabel, typePrompt, confirmField);
        pane.setContent(content);

        javafx.scene.control.ButtonType cancelBtn = new javafx.scene.control.ButtonType(
                "Back", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
        javafx.scene.control.ButtonType doIt = new javafx.scene.control.ButtonType(
                "Cancel & Terminate", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().setAll(cancelBtn, doIt);
        javafx.scene.Node doItNode = pane.lookupButton(doIt);
        doItNode.setDisable(true);
        ((javafx.scene.control.Button) doItNode).getStyleClass().addAll("button", "button-danger");
        confirmField.textProperty().addListener((o, oldV, newV) ->
                doItNode.setDisable(!"CANCEL".equals(newV == null ? "" : newV.trim())));

        dialog.setResultConverter(bt -> bt == doIt);
        return dialog.showAndWait().orElse(false);
    }

    /**
     * After the spot-requests list refreshes, fetch AWS state-transition reasons
     * for any terminated underlying instances (sir-* rows). Runs on backgroundExecutor;
     * back-fills {@code row.terminationReason} for each matching SpotInstance and
     * refreshes the table on the FX thread so the Status column tooltip updates.
     */
    private void fetchAndAttachTerminationReasons(
            javafx.collections.ObservableList<com.agency.mtacontrol.model.SpotInstance> rows,
            javafx.scene.control.TableView<com.agency.mtacontrol.model.SpotInstance> table) {
        java.util.List<String> instanceIds = rows.stream()
                .filter(r -> r.getInstanceId() != null
                        && !r.getInstanceId().isBlank()
                        && r.getInstanceId().startsWith("i-")
                        && r.getStatus() != null
                        && r.getStatus().toLowerCase().startsWith("instance-terminated"))
                .map(com.agency.mtacontrol.model.SpotInstance::getInstanceId)
                .distinct()
                .collect(java.util.stream.Collectors.toList());
        if (instanceIds.isEmpty()) return;

        backgroundExecutor.submit(() -> {
            try {
                AWSClientFactory factory = createActiveClientFactory();
                try (var ec2 = factory.createEc2Client()) {
                    com.agency.mtacontrol.service.cloud.SpotInstanceService svc =
                            new com.agency.mtacontrol.service.cloud.SpotInstanceService(ec2);
                    // Chunk to avoid huge single-call payloads.
                    java.util.Map<String, String> reasons = new java.util.HashMap<>();
                    for (int i = 0; i < instanceIds.size(); i += 100) {
                        java.util.List<String> batch = instanceIds.subList(i, Math.min(i + 100, instanceIds.size()));
                        reasons.putAll(svc.fetchInstanceTerminationReasons(batch));
                    }
                    if (reasons.isEmpty()) return;
                    Platform.runLater(() -> {
                        for (com.agency.mtacontrol.model.SpotInstance row : rows) {
                            String reason = reasons.get(row.getInstanceId());
                            if (reason != null) row.setTerminationReason(reason);
                        }
                        table.refresh();
                    });
                }
            } catch (Exception ex) {
                log.warn("Failed to fetch instance termination reasons", ex);
            }
        });
    }

    /**
     * Cell factory for string columns that may overflow horizontally — adds a tooltip
     * showing the full value on hover so truncated text remains discoverable.
     */
    private static <S> javafx.scene.control.TableCell<S, String> truncatableCellInstance() {
        return new javafx.scene.control.TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setTooltip(null); return; }
                setText(item);
                setTooltip("-".equals(item) ? null : new Tooltip(item));
            }
        };
    }

    private static <S> javafx.scene.control.TableCell<S, String> truncatableCell() {
        return truncatableCellInstance();
    }

    // ===== Azure Cloud Views =====

    /**
     * Build the Azure Virtual Machines view.
     */
    private Pane buildAzureVmsView() {
        VBox view = new VBox(12);

        Label title = new Label("Azure Virtual Machines");
        title.getStyleClass().add("page-title");

        Label countLabel = new Label("(" + cachedAzureVms.size() + ")");
        countLabel.getStyleClass().add("page-count");

        HBox titleBox = new HBox(8, title, countLabel);
        titleBox.setAlignment(Pos.CENTER_LEFT);

        // Status message
        Label statusLabel = new Label();
        statusLabel.setWrapText(true);
        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.WARNING);
        statusLabel.setVisible(false);
        statusLabel.setManaged(false);

        // Search/Filter bar
        SearchFilterBar<Server> searchBar = new SearchFilterBar<>();
        searchBar.addFilterAttribute("Name", s -> s.getLabel() != null ? s.getLabel() : "");
        searchBar.addFilterAttribute("VM ID", Server::getId);
        searchBar.addFilterAttribute("State", s -> s.getInstanceState() != null ? s.getInstanceState().name().toLowerCase() : "");
        searchBar.addFilterAttribute("Size", s -> s.getInstanceType() != null ? s.getInstanceType() : "");
        searchBar.addFilterAttribute("Region", s -> s.getRegion() != null ? s.getRegion() : "");
        searchBar.addFilterAttribute("Public IP", s -> s.getPrimaryPublicIp() != null ? s.getPrimaryPublicIp() : "");

        searchBar.setAllAttributesMatcher((vm, searchText) -> {
            String search = searchText.toLowerCase();
            return (vm.getLabel() != null && vm.getLabel().toLowerCase().contains(search)) ||
                   (vm.getId() != null && vm.getId().toLowerCase().contains(search)) ||
                   (vm.getInstanceState() != null && vm.getInstanceState().name().toLowerCase().contains(search)) ||
                   (vm.getInstanceType() != null && vm.getInstanceType().toLowerCase().contains(search)) ||
                   (vm.getRegion() != null && vm.getRegion().toLowerCase().contains(search)) ||
                   (vm.getPrimaryPublicIp() != null && vm.getPrimaryPublicIp().toLowerCase().contains(search));
        });

        filteredAzureVms.setAll(cachedAzureVms);
        searchBar.setItems(cachedAzureVms, filteredAzureVms);

        // VMs table
        TableView<Server> table = new TableView<>();
        table.setItems(filteredAzureVms);
        TableViewStyler.applyProfessionalStyle(table);
        table.setPlaceholder(EmptyState.noCloudAccounts(null).compact());
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        // Name column
        TableColumn<Server, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getLabel() != null ? data.getValue().getLabel() : "-"));
        nameCol.setPrefWidth(150);

        // State column with status indicator
        TableColumn<Server, Server.Status> stateCol = new TableColumn<>("State");
        stateCol.setCellValueFactory(data -> new javafx.beans.property.SimpleObjectProperty<>(data.getValue().getInstanceState()));
        stateCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Server.Status state, boolean empty) {
                super.updateItem(state, empty);
                if (empty || state == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    String color = switch(state) {
                        case RUNNING -> "#1d8102";
                        case STOPPED -> "#6c757d";
                        case PENDING -> "#ff9800";
                        default -> "#6c757d";
                    };
                    javafx.scene.shape.Circle circle = new javafx.scene.shape.Circle(5);
                    circle.setFill(javafx.scene.paint.Color.web(color));
                    Label lbl = new Label(state.name().toLowerCase(), circle);
                    lbl.setGraphicTextGap(6);
                    setGraphic(lbl);
                }
            }
        });
        stateCol.setPrefWidth(100);

        // Size column
        TableColumn<Server, String> sizeCol = new TableColumn<>("Size");
        sizeCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getInstanceType() != null ? data.getValue().getInstanceType() : "-"));
        sizeCol.setPrefWidth(120);

        // Region column
        TableColumn<Server, String> regionCol = new TableColumn<>("Region");
        regionCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getRegion() != null ? data.getValue().getRegion() : "-"));
        regionCol.setPrefWidth(120);

        // Public IP column
        TableColumn<Server, String> ipCol = new TableColumn<>("Public IP");
        ipCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getPrimaryPublicIp() != null ? data.getValue().getPrimaryPublicIp() : "-"));
        ipCol.setPrefWidth(130);

        // SSH status column
        TableColumn<Server, String> azureSshCol = new TableColumn<>("SSH");
        azureSshCol.setCellValueFactory(data -> {
            com.agency.mtacontrol.model.Vault v = vaultService != null ? vaultService.getCurrentVault() : null;
            if (v == null) return new javafx.beans.property.SimpleStringProperty("\u2014");
            var resolved = com.agency.mtacontrol.service.ssh.SshCredentialResolver.resolve(v, data.getValue());
            if (resolved != null) return new javafx.beans.property.SimpleStringProperty(resolved.getSource().getDisplayName());
            return new javafx.beans.property.SimpleStringProperty("None");
        });
        azureSshCol.setPrefWidth(90);
        azureSshCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setGraphic(null); return; }
                String c = "None".equals(item) ? AppTheme.DANGER : AppTheme.SUCCESS;
                javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(3);
                dot.setFill(javafx.scene.paint.Color.web(c));
                Label l = new Label(item);
                l.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-text-fill: " + c + "; -fx-font-weight: 600;");
                HBox b = new HBox(4, dot, l); b.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                setGraphic(b); setText(null);
            }
        });

        // SPF column for Azure VMs
        TableColumn<Server, String> azureSpfCol = new TableColumn<>("SPF");
        azureSpfCol.setCellValueFactory(data -> {
            com.agency.mtacontrol.model.Vault v = vaultService != null ? vaultService.getCurrentVault() : null;
            if (v == null) return new javafx.beans.property.SimpleStringProperty("\u2014");
            var recs = v.findDnsRecordsByServerIps(data.getValue().getAllPublicIps());
            for (var r : recs) {
                if (r.hasSpf())
                    return new javafx.beans.property.SimpleStringProperty(r.getSpfSubdomain());
            }
            return new javafx.beans.property.SimpleStringProperty("\u2014");
        });
        azureSpfCol.setPrefWidth(100);

        table.getColumns().addAll(nameCol, stateCol, sizeCol, regionCol, ipCol, azureSpfCol, azureSshCol);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        // Double-click to open details
        table.setRowFactory(tv -> {
            TableRow<Server> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    showInstanceDetailsDialog(row.getItem());
                }
            });
            return row;
        });

        // Context menu
        ContextMenu azureContextMenu = new ContextMenu();

        MenuItem azureViewDetailsItem = new MenuItem("View Details");
        FontIcon azureViewDetailsIcon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        azureViewDetailsIcon.setIconSize(14);
        azureViewDetailsIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        azureViewDetailsItem.setGraphic(azureViewDetailsIcon);
        azureViewDetailsItem.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) showInstanceDetailsDialog(selected);
        });

        MenuItem azureCopyIp = new MenuItem("Copy Public IP");
        FontIcon azureCopyIpIcon = new FontIcon(FontAwesomeSolid.COPY);
        azureCopyIpIcon.setIconSize(14);
        azureCopyIpIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        azureCopyIp.setGraphic(azureCopyIpIcon);
        azureCopyIp.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null && selected.getPrimaryPublicIp() != null) {
                copyToClipboard(selected.getPrimaryPublicIp());
                ToastNotification.success("Public IP copied: " + selected.getPrimaryPublicIp());
            }
        });

        MenuItem azureCopyId = new MenuItem("Copy VM ID");
        FontIcon azureCopyIdIcon = new FontIcon(FontAwesomeSolid.HASHTAG);
        azureCopyIdIcon.setIconSize(14);
        azureCopyIdIcon.setIconColor(Color.web(AppTheme.NEUTRAL));
        azureCopyId.setGraphic(azureCopyIdIcon);
        azureCopyId.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null && selected.getId() != null) {
                copyToClipboard(selected.getId());
                ToastNotification.success("VM ID copied: " + selected.getId());
            }
        });

        azureContextMenu.getItems().addAll(azureViewDetailsItem, new SeparatorMenuItem(), azureCopyIp, azureCopyId);
        table.setContextMenu(azureContextMenu);

        // Rename feature: inline-edit (double-click Name cell) + Rename context menu items.
        AzureRenameService azureRenameService = new AzureRenameService(
                () -> {
                    CloudAccount acc = cloudAccountRegistry.getVisibleAzureAccounts().stream()
                            .findFirst().orElse(null);
                    if (acc == null) return null;
                    com.agency.mtacontrol.service.cloud.common.CloudService svc =
                            cloudAccountRegistry.getCloudService(acc);
                    if (svc instanceof com.agency.mtacontrol.service.cloud.azure.AzureCloudService azureSvc) {
                        return azureSvc.getAzureResourceManager();
                    }
                    return null;
                },
                r -> backgroundExecutor.submit(r));
        RenameTableIntegration.install(table, nameCol, azureRenameService);

        // Action toolbar
        HBox actionBar = createProfessionalToolbar();

        Button refreshBtn = createToolbarButton("Refresh", FontAwesomeSolid.SYNC);
        Region tbSep1 = createToolbarSeparator();
        Button azureDetailsBtn = createToolbarButton("Details", FontAwesomeSolid.INFO_CIRCLE);
        azureDetailsBtn.setDisable(true);
        Button startBtn = createToolbarButton("Start", FontAwesomeSolid.PLAY, "button-success");
        startBtn.setDisable(true);
        Button stopBtn = createToolbarButton("Stop", FontAwesomeSolid.STOP, "button-danger");
        stopBtn.setDisable(true);
        Button restartBtn = createToolbarButton("Restart", FontAwesomeSolid.REDO, "button-warning");
        restartBtn.setDisable(true);
        Region tbSep2 = createToolbarSeparator();
        Button deleteVmBtn = createToolbarButton("Delete", FontAwesomeSolid.TRASH_ALT, "button-danger");
        deleteVmBtn.setDisable(true);

        // Spacer to push create to the right
        Region azureSpacer = new Region();
        HBox.setHgrow(azureSpacer, Priority.ALWAYS);

        Button createVmBtn = createToolbarButton("Create VM", FontAwesomeSolid.PLUS, "button-accent");

        actionBar.getChildren().addAll(refreshBtn, tbSep1, azureDetailsBtn, startBtn, stopBtn, restartBtn,
                tbSep2, deleteVmBtn, azureSpacer, createVmBtn);

        // Details button action
        azureDetailsBtn.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) showInstanceDetailsDialog(selected);
        });

        // Enable/disable buttons based on selection
        table.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            boolean hasSelection = !table.getSelectionModel().isEmpty();
            azureDetailsBtn.setDisable(!hasSelection);
            deleteVmBtn.setDisable(!hasSelection);
            if (hasSelection && newVal != null) {
                Server.Status state = newVal.getInstanceState();
                startBtn.setDisable(state == Server.Status.RUNNING);
                stopBtn.setDisable(state == Server.Status.STOPPED);
                restartBtn.setDisable(state != Server.Status.RUNNING);
            } else {
                startBtn.setDisable(true);
                stopBtn.setDisable(true);
                restartBtn.setDisable(true);
            }
        });

        // Refresh action - using Azure CloudService
        Runnable refreshAction = () -> {
            CloudAccount azureAccount = cloudAccountRegistry.getVisibleAzureAccounts().stream()
                    .findFirst().orElse(null);

            if (azureAccount == null) {
                statusLabel.setText("⚠ No Azure account configured. Configure Azure credentials in Settings.");
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);
                return;
            }

            statusLabel.setVisible(false);
            statusLabel.setManaged(false);
            refreshBtn.setDisable(true);
            refreshBtn.setText("Loading...");

            Task<List<Server>> discoveryTask = new Task<>() {
                @Override
                protected List<Server> call() {
                    com.agency.mtacontrol.service.cloud.common.CloudService service =
                            cloudAccountRegistry.getCloudService(azureAccount);
                    return service != null ? service.listServers() : java.util.Collections.emptyList();
                }
            };

            discoveryTask.setOnSucceeded(event -> {
                List<Server> vms = discoveryTask.getValue();
                cachedAzureVms.setAll(vms);
                countLabel.setText("(" + vms.size() + ")");
                refreshBtn.setDisable(false);
                refreshBtn.setText("Refresh");
                ToastNotification.success("Found " + vms.size() + " Azure VMs");
            });

            discoveryTask.setOnFailed(event -> {
                refreshBtn.setDisable(false);
                refreshBtn.setText("Refresh");
                Throwable ex = discoveryTask.getException();
                statusLabel.setText("✗ Failed to list Azure VMs: " + (ex != null ? ex.getMessage() : "Unknown error"));
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);
                log.error("Failed to refresh Azure VMs", ex);
            });

            backgroundExecutor.submit(discoveryTask);
        };

        refreshBtn.setOnAction(e -> refreshAction.run());

        // VM control actions
        startBtn.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                executeAzureVmAction("Start", selected, statusLabel, refreshAction);
            }
        });

        stopBtn.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                executeAzureVmAction("Stop", selected, statusLabel, refreshAction);
            }
        });

        restartBtn.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                executeAzureVmAction("Restart", selected, statusLabel, refreshAction);
            }
        });

        // Create VM action
        createVmBtn.setOnAction(e -> PermissionGuard.guard(createVmBtn, Permission.AZURE_VM_CREATE, "create Azure VMs", () -> {
            CreateAzureVMDialog dialog = new CreateAzureVMDialog();
            dialog.initOwner(root.getScene().getWindow());
            dialog.showAndWait().ifPresent(config -> {
                statusLabel.setText("⏳ Creating Azure VM: " + config.getName() + "...");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.INFO);
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);

                Task<com.agency.mtacontrol.service.cloud.common.OperationResult> createTask = new Task<>() {
                    @Override
                    protected com.agency.mtacontrol.service.cloud.common.OperationResult call() {
                        CloudAccount azureAccount = cloudAccountRegistry.getVisibleAzureAccounts().stream()
                                .findFirst().orElse(null);
                        if (azureAccount == null) {
                            return com.agency.mtacontrol.service.cloud.common.OperationResult.failure("No Azure account configured");
                        }
                        com.agency.mtacontrol.service.cloud.common.CloudService service =
                                cloudAccountRegistry.getCloudService(azureAccount);
                        if (service == null) {
                            return com.agency.mtacontrol.service.cloud.common.OperationResult.failure("Azure service not available");
                        }
                        return service.createServer(config);
                    }
                };

                createTask.setOnSucceeded(ev -> {
                    com.agency.mtacontrol.service.cloud.common.OperationResult result = createTask.getValue();
                    if (result.isSuccess()) {
                        statusLabel.setText("✓ " + result.getMessage());
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.SUCCESS);
                        ToastNotification.success("VM created: " + config.getName());
                        Timeline autoRefresh = new Timeline(new KeyFrame(Duration.seconds(3), ev2 -> refreshAction.run()));
                        autoRefresh.play();
                    } else {
                        statusLabel.setText("✗ " + result.getMessage());
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                        ToastNotification.error("VM creation failed: " + result.getMessage());
                    }
                });

                createTask.setOnFailed(ev -> {
                    Throwable ex = createTask.getException();
                    statusLabel.setText("✗ VM creation failed: " + ex.getMessage());
                    com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                    ToastNotification.error("VM creation failed: " + ex.getMessage());
                    log.error("Azure VM creation failed", ex);
                });

                backgroundExecutor.submit(createTask);
            });
        }));

        // Delete VM action
        deleteVmBtn.setOnAction(e -> PermissionGuard.guard(deleteVmBtn, Permission.AZURE_VM_DELETE, "delete Azure VMs", () -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) return;

            ConfirmationDialog deleteDialog = new ConfirmationDialog(
                    "Delete Azure VM: " + selected.getDisplayName() + "?",
                    "Resource Group: " + (selected.getRegion() != null ? selected.getRegion() : "Unknown"),
                    ConfirmationDialog.ConfirmationType.DANGER, "DELETE", "Cancel");
            deleteDialog.addWarning("This will permanently delete the virtual machine and its OS disk.");
            deleteDialog.requireConfirmation("I understand this action cannot be undone");

            deleteDialog.showAndWait().ifPresent(confirmed -> {
                if (confirmed) {
                    statusLabel.setText("⏳ Deleting VM: " + selected.getDisplayName() + "...");
                    com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.INFO);
                    statusLabel.setVisible(true);
                    statusLabel.setManaged(true);

                    Task<com.agency.mtacontrol.service.cloud.common.OperationResult> deleteTask = new Task<>() {
                        @Override
                        protected com.agency.mtacontrol.service.cloud.common.OperationResult call() {
                            CloudAccount azureAccount = cloudAccountRegistry.getVisibleAzureAccounts().stream()
                                    .findFirst().orElse(null);
                            if (azureAccount == null) {
                                return com.agency.mtacontrol.service.cloud.common.OperationResult.failure("No Azure account configured");
                            }
                            com.agency.mtacontrol.service.cloud.common.CloudService service =
                                    cloudAccountRegistry.getCloudService(azureAccount);
                            if (service == null) {
                                return com.agency.mtacontrol.service.cloud.common.OperationResult.failure("Azure service not available");
                            }
                            return service.deleteServer(selected.getId());
                        }
                    };

                    deleteTask.setOnSucceeded(ev -> {
                        com.agency.mtacontrol.service.cloud.common.OperationResult result = deleteTask.getValue();
                        if (result.isSuccess()) {
                            statusLabel.setText("✓ VM deleted: " + selected.getDisplayName());
                            com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.SUCCESS);
                            ToastNotification.success("VM deleted: " + selected.getDisplayName());
                            Timeline autoRefresh = new Timeline(new KeyFrame(Duration.seconds(2), ev2 -> refreshAction.run()));
                            autoRefresh.play();
                        } else {
                            statusLabel.setText("✗ " + result.getMessage());
                            com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                            ToastNotification.error("Delete failed: " + result.getMessage());
                        }
                    });

                    deleteTask.setOnFailed(ev -> {
                        Throwable ex = deleteTask.getException();
                        statusLabel.setText("✗ Delete failed: " + ex.getMessage());
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                        ToastNotification.error("Delete failed: " + ex.getMessage());
                        log.error("Azure VM deletion failed", ex);
                    });

                    backgroundExecutor.submit(deleteTask);
                }
            });
        }));

        VBox.setVgrow(table, Priority.ALWAYS);
        view.getChildren().addAll(titleBox, searchBar, statusLabel, actionBar, table);
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(50, titleBox, searchBar, actionBar, table).play();

        return view;
    }

    /**
     * Execute an Azure VM action (start, stop, restart).
     */
    private void executeAzureVmAction(String action, Server vm, Label statusLabel, Runnable refreshAction) {
        statusLabel.setText("⏳ " + action + "ing VM: " + vm.getDisplayName() + "...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.INFO);
        statusLabel.setVisible(true);
        statusLabel.setManaged(true);

        Task<com.agency.mtacontrol.service.cloud.common.OperationResult> task = new Task<>() {
            @Override
            protected com.agency.mtacontrol.service.cloud.common.OperationResult call() {
                CloudAccount azureAccount = cloudAccountRegistry.getVisibleAzureAccounts().stream()
                        .findFirst().orElse(null);

                if (azureAccount == null) {
                    return com.agency.mtacontrol.service.cloud.common.OperationResult.failure("No Azure account configured");
                }

                com.agency.mtacontrol.service.cloud.common.CloudService service =
                        cloudAccountRegistry.getCloudService(azureAccount);
                if (service == null) {
                    return com.agency.mtacontrol.service.cloud.common.OperationResult.failure("Azure service not available");
                }

                return switch (action) {
                    case "Start" -> service.startServer(vm.getId());
                    case "Stop" -> service.stopServer(vm.getId(), false);
                    case "Restart" -> service.rebootServer(vm.getId());
                    default -> com.agency.mtacontrol.service.cloud.common.OperationResult.failure("Unknown action");
                };
            }
        };

        task.setOnSucceeded(event -> {
            com.agency.mtacontrol.service.cloud.common.OperationResult result = task.getValue();
            if (result.isSuccess()) {
                statusLabel.setText("✓ " + action + " successful for: " + vm.getDisplayName());
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.SUCCESS);
                ToastNotification.success(action + " VM: " + vm.getDisplayName());
                // Refresh after a delay
                Timeline refresh = new Timeline(new KeyFrame(Duration.seconds(2), e -> refreshAction.run()));
                refresh.play();
            } else {
                statusLabel.setText("✗ " + action + " failed: " + result.getMessage());
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
            }
        });

        task.setOnFailed(event -> {
            Throwable ex = task.getException();
            statusLabel.setText("✗ " + action + " failed: " + (ex != null ? ex.getMessage() : "Unknown error"));
            com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
            log.error("Azure VM " + action + " failed", ex);
        });

        backgroundExecutor.submit(task);
    }

    /**
     * Build the Azure Public IPs view.
     */
    private Pane buildAzurePublicIpsView() {
        VBox view = new VBox(12);

        Label title = new Label("Azure Public IP Addresses");
        title.getStyleClass().add("page-title");

        Label countLabel = new Label("(" + cachedAzurePublicIps.size() + ")");
        countLabel.getStyleClass().add("page-count");

        HBox titleBox = new HBox(8, title, countLabel);
        titleBox.setAlignment(Pos.CENTER_LEFT);

        // Status message
        Label statusLabel = new Label();
        statusLabel.setWrapText(true);
        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.WARNING);
        statusLabel.setVisible(false);
        statusLabel.setManaged(false);

        // IPs table
        TableView<com.agency.mtacontrol.service.cloud.common.CloudPublicIP> table = new TableView<>();
        table.setItems(cachedAzurePublicIps);
        TableViewStyler.applyProfessionalStyle(table);
        table.setPlaceholder(EmptyState.noIpAddresses().compact());
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        // IP Address column
        TableColumn<com.agency.mtacontrol.service.cloud.common.CloudPublicIP, String> ipCol = new TableColumn<>("IP Address");
        ipCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(data.getValue().getPublicIp()));
        ipCol.setPrefWidth(140);

        // Resource Group column
        TableColumn<com.agency.mtacontrol.service.cloud.common.CloudPublicIP, String> rgCol = new TableColumn<>("Resource Group");
        rgCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getResourceGroup() != null ? data.getValue().getResourceGroup() : "-"));
        rgCol.setPrefWidth(150);

        // Associated Resource column
        TableColumn<com.agency.mtacontrol.service.cloud.common.CloudPublicIP, String> assocCol = new TableColumn<>("Associated To");
        assocCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getAssociationId() != null ? data.getValue().getAssociationId() : "Not associated"));
        assocCol.setPrefWidth(180);

        table.getColumns().addAll(ipCol, rgCol, assocCol);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        // Action toolbar
        HBox actionBar = createProfessionalToolbar();

        Button refreshBtn = createToolbarButton("Refresh", FontAwesomeSolid.SYNC);
        Region tbSep1 = createToolbarSeparator();
        Button allocateBtn = createToolbarButton("Allocate", FontAwesomeSolid.PLUS, "button-primary");
        Button releaseBtn = createToolbarButton("Release", FontAwesomeSolid.TRASH_ALT, "button-danger");
        releaseBtn.setDisable(true);

        actionBar.getChildren().addAll(refreshBtn, tbSep1, allocateBtn, releaseBtn);

        // Enable/disable based on selection
        table.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            releaseBtn.setDisable(newVal == null || newVal.isAssociated());
        });

        // Refresh action
        Runnable refreshAction = () -> {
            CloudAccount azureAccount = cloudAccountRegistry.getVisibleAzureAccounts().stream()
                    .findFirst().orElse(null);

            if (azureAccount == null) {
                statusLabel.setText("⚠ No Azure account configured. Configure Azure credentials in Settings.");
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);
                return;
            }

            statusLabel.setVisible(false);
            statusLabel.setManaged(false);
            refreshBtn.setDisable(true);
            refreshBtn.setText("Loading...");

            Task<List<com.agency.mtacontrol.service.cloud.common.CloudPublicIP>> discoveryTask = new Task<>() {
                @Override
                protected List<com.agency.mtacontrol.service.cloud.common.CloudPublicIP> call() {
                    com.agency.mtacontrol.service.cloud.common.CloudService service =
                            cloudAccountRegistry.getCloudService(azureAccount);
                    return service != null ? service.listPublicIPs() : java.util.Collections.emptyList();
                }
            };

            discoveryTask.setOnSucceeded(event -> {
                List<com.agency.mtacontrol.service.cloud.common.CloudPublicIP> ips = discoveryTask.getValue();
                cachedAzurePublicIps.setAll(ips);
                countLabel.setText("(" + ips.size() + ")");
                refreshBtn.setDisable(false);
                refreshBtn.setText("Refresh");
                ToastNotification.success("Found " + ips.size() + " Azure Public IPs");
            });

            discoveryTask.setOnFailed(event -> {
                refreshBtn.setDisable(false);
                refreshBtn.setText("Refresh");
                Throwable ex = discoveryTask.getException();
                statusLabel.setText("✗ Failed to list Azure IPs: " + (ex != null ? ex.getMessage() : "Unknown error"));
                statusLabel.setVisible(true);
                statusLabel.setManaged(true);
                log.error("Failed to refresh Azure Public IPs", ex);
            });

            backgroundExecutor.submit(discoveryTask);
        };

        refreshBtn.setOnAction(e -> refreshAction.run());

        VBox.setVgrow(table, Priority.ALWAYS);
        view.getChildren().addAll(titleBox, statusLabel, actionBar, table);
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(50, titleBox, actionBar, table).play();

        return view;
    }

    // ===== Manual Servers Views =====

    /**
     * Build the Manual Servers view.
     */
    private Pane buildManualServersView() {
        VBox view = new VBox(12);

        Label title = new Label("Manual VPS Servers");
        title.getStyleClass().add("page-title");

        Label countLabel = new Label("(" + cachedManualServers.size() + ")");
        countLabel.getStyleClass().add("page-count");

        HBox titleBox = new HBox(8, title, countLabel);
        titleBox.setAlignment(Pos.CENTER_LEFT);

        // Status message
        Label statusLabel = new Label();
        statusLabel.setWrapText(true);
        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.WARNING);
        statusLabel.setVisible(false);
        statusLabel.setManaged(false);

        // Search/Filter bar
        SearchFilterBar<Server> searchBar = new SearchFilterBar<>();
        searchBar.addFilterAttribute("Label", s -> s.getLabel() != null ? s.getLabel() : "");
        searchBar.addFilterAttribute("Host", s -> s.getSshHost() != null ? s.getSshHost() : "");
        searchBar.addFilterAttribute("Username", s -> s.getSshUsername() != null ? s.getSshUsername() : "");
        searchBar.addFilterAttribute("IP", s -> s.getPrimaryPublicIp() != null ? s.getPrimaryPublicIp() : "");

        searchBar.setAllAttributesMatcher((server, searchText) -> {
            String search = searchText.toLowerCase();
            return (server.getLabel() != null && server.getLabel().toLowerCase().contains(search)) ||
                   (server.getSshHost() != null && server.getSshHost().toLowerCase().contains(search)) ||
                   (server.getSshUsername() != null && server.getSshUsername().toLowerCase().contains(search)) ||
                   (server.getPrimaryPublicIp() != null && server.getPrimaryPublicIp().toLowerCase().contains(search));
        });

        filteredManualServers.setAll(cachedManualServers);
        searchBar.setItems(cachedManualServers, filteredManualServers);

        // Servers table
        TableView<Server> table = new TableView<>();
        table.setItems(filteredManualServers);
        TableViewStyler.applyProfessionalStyle(table);
        table.setPlaceholder(EmptyState.emptyTable("servers").compact());
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        // Label column
        TableColumn<Server, String> labelCol = new TableColumn<>("Label");
        labelCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getLabel() != null ? data.getValue().getLabel() : "-"));
        labelCol.setPrefWidth(150);

        // Host column
        TableColumn<Server, String> hostCol = new TableColumn<>("SSH Host");
        hostCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getSshHost() != null ? data.getValue().getSshHost() : "-"));
        hostCol.setPrefWidth(150);

        // Port column
        TableColumn<Server, Integer> portCol = new TableColumn<>("Port");
        portCol.setCellValueFactory(data -> new javafx.beans.property.SimpleObjectProperty<>(data.getValue().getSshPort()));
        portCol.setPrefWidth(60);

        // Username column
        TableColumn<Server, String> userCol = new TableColumn<>("Username");
        userCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getSshUsername() != null ? data.getValue().getSshUsername() : "-"));
        userCol.setPrefWidth(100);

        // Auth Type column
        TableColumn<Server, String> authCol = new TableColumn<>("Auth");
        authCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getSshAuthType() != null ? data.getValue().getSshAuthType() : "key"));
        authCol.setPrefWidth(80);

        // Status column
        TableColumn<Server, Server.Status> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> new javafx.beans.property.SimpleObjectProperty<>(data.getValue().getInstanceState()));
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Server.Status state, boolean empty) {
                super.updateItem(state, empty);
                if (empty || state == null) {
                    setText("Unknown");
                    setGraphic(null);
                } else {
                    String color = switch(state) {
                        case RUNNING -> "#1d8102";
                        case UNREACHABLE -> "#dc3545";
                        default -> "#6c757d";
                    };
                    javafx.scene.shape.Circle circle = new javafx.scene.shape.Circle(5);
                    circle.setFill(javafx.scene.paint.Color.web(color));
                    Label lbl = new Label(state.name().toLowerCase(), circle);
                    lbl.setGraphicTextGap(6);
                    setGraphic(lbl);
                }
            }
        });
        statusCol.setPrefWidth(100);

        // SSH credential source column
        TableColumn<Server, String> vpsSshCol = new TableColumn<>("SSH Source");
        vpsSshCol.setCellValueFactory(data -> {
            com.agency.mtacontrol.model.Vault v = vaultService != null ? vaultService.getCurrentVault() : null;
            if (v == null) return new javafx.beans.property.SimpleStringProperty("\u2014");
            var resolved = com.agency.mtacontrol.service.ssh.SshCredentialResolver.resolve(v, data.getValue());
            if (resolved != null) return new javafx.beans.property.SimpleStringProperty(resolved.getSource().getDisplayName());
            return new javafx.beans.property.SimpleStringProperty("None");
        });
        vpsSshCol.setPrefWidth(100);
        vpsSshCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setGraphic(null); return; }
                String c = "None".equals(item) ? AppTheme.DANGER : AppTheme.SUCCESS;
                javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(3);
                dot.setFill(javafx.scene.paint.Color.web(c));
                Label l = new Label(item);
                l.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-text-fill: " + c + "; -fx-font-weight: 600;");
                HBox b = new HBox(4, dot, l); b.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                setGraphic(b); setText(null);
            }
        });

        // SPF column for VPS
        TableColumn<Server, String> vpsSpfCol = new TableColumn<>("SPF");
        vpsSpfCol.setCellValueFactory(data -> {
            com.agency.mtacontrol.model.Vault v = vaultService != null ? vaultService.getCurrentVault() : null;
            if (v == null) return new javafx.beans.property.SimpleStringProperty("\u2014");
            var recs = v.findDnsRecordsByServerIps(data.getValue().getAllPublicIps());
            for (var r : recs) {
                if (r.hasSpf())
                    return new javafx.beans.property.SimpleStringProperty(r.getSpfSubdomain());
            }
            return new javafx.beans.property.SimpleStringProperty("\u2014");
        });
        vpsSpfCol.setPrefWidth(100);

        table.getColumns().addAll(labelCol, hostCol, portCol, userCol, authCol, vpsSpfCol, vpsSshCol, statusCol);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        // Double-click to open details
        table.setRowFactory(tv -> {
            TableRow<Server> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    showInstanceDetailsDialog(row.getItem());
                }
            });
            return row;
        });

        // Context menu
        ContextMenu vpsContextMenu = new ContextMenu();

        MenuItem vpsViewDetailsItem = new MenuItem("View Details");
        FontIcon vpsViewDetailsIcon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        vpsViewDetailsIcon.setIconSize(14);
        vpsViewDetailsIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        vpsViewDetailsItem.setGraphic(vpsViewDetailsIcon);
        vpsViewDetailsItem.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) showInstanceDetailsDialog(selected);
        });

        MenuItem vpsCopyHost = new MenuItem("Copy SSH Host");
        FontIcon vpsCopyHostIcon = new FontIcon(FontAwesomeSolid.COPY);
        vpsCopyHostIcon.setIconSize(14);
        vpsCopyHostIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        vpsCopyHost.setGraphic(vpsCopyHostIcon);
        vpsCopyHost.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null && selected.getSshHost() != null) {
                copyToClipboard(selected.getSshHost());
                ToastNotification.success("SSH Host copied: " + selected.getSshHost());
            }
        });

        MenuItem vpsCopyIp = new MenuItem("Copy Public IP");
        FontIcon vpsCopyIpIcon = new FontIcon(FontAwesomeSolid.COPY);
        vpsCopyIpIcon.setIconSize(14);
        vpsCopyIpIcon.setIconColor(Color.web(AppTheme.NEUTRAL));
        vpsCopyIp.setGraphic(vpsCopyIpIcon);
        vpsCopyIp.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null && selected.getPrimaryPublicIp() != null) {
                copyToClipboard(selected.getPrimaryPublicIp());
                ToastNotification.success("Public IP copied: " + selected.getPrimaryPublicIp());
            }
        });

        vpsContextMenu.getItems().addAll(vpsViewDetailsItem, new SeparatorMenuItem(), vpsCopyHost, vpsCopyIp);
        table.setContextMenu(vpsContextMenu);

        // Rename feature: inline-edit on the Label column + context menu items.
        ManualServerRenameService manualRenameService = new ManualServerRenameService(vaultService);
        RenameTableIntegration.install(table, labelCol, manualRenameService);

        // Action toolbar
        HBox actionBar = createProfessionalToolbar();

        Button refreshBtn = createToolbarButton("Refresh", FontAwesomeSolid.SYNC);
        Region tbSep1 = createToolbarSeparator();
        Button vpsDetailsBtn = createToolbarButton("Details", FontAwesomeSolid.INFO_CIRCLE);
        vpsDetailsBtn.setDisable(true);
        Button addBtn = createToolbarButton("Add Server", FontAwesomeSolid.PLUS, "button-primary");
        Button editBtn = createToolbarButton("Edit", FontAwesomeSolid.EDIT);
        editBtn.setDisable(true);
        Button deleteBtn = createToolbarButton("Delete", FontAwesomeSolid.TRASH_ALT, "button-danger");
        deleteBtn.setDisable(true);
        Region tbSep2 = createToolbarSeparator();
        Button testBtn = createToolbarButton("Test Connection", FontAwesomeSolid.PLUG, "button-success");
        testBtn.setDisable(true);

        actionBar.getChildren().addAll(refreshBtn, tbSep1, vpsDetailsBtn, addBtn, editBtn, deleteBtn,
                tbSep2, testBtn);

        // Details button action
        vpsDetailsBtn.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) showInstanceDetailsDialog(selected);
        });

        // Enable/disable based on selection
        table.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            boolean hasSelection = newVal != null;
            vpsDetailsBtn.setDisable(!hasSelection);
            editBtn.setDisable(!hasSelection);
            deleteBtn.setDisable(!hasSelection);
            testBtn.setDisable(!hasSelection);
        });

        // Refresh from vault
        Runnable refreshAction = () -> {
            Vault vault = vaultService.getCurrentVault();
            if (vault != null) {
                List<Server> servers = vault.getVisibleManualServers();
                cachedManualServers.setAll(servers != null ? servers : java.util.Collections.emptyList());
                countLabel.setText("(" + cachedManualServers.size() + ")");
            }
        };

        refreshBtn.setOnAction(e -> refreshAction.run());

        // Add server action
        addBtn.setOnAction(e -> PermissionGuard.guard(addBtn, Permission.MANUAL_SERVER_MANAGE, "add manual servers", () -> {
            AddManualServerDialog dialog = new AddManualServerDialog(vaultService, null);
            dialog.initOwner(root.getScene().getWindow());
            dialog.showAndWait().ifPresent(server -> {
                Vault vault = vaultService.getCurrentVault();
                if (vault != null) {
                    vault.addManualServer(server);
                    try {
                        vaultService.saveCurrentVaultAsync();
                        refreshAction.run();
                        ToastNotification.success("Server added: " + server.getLabel());
                        UserSession.getInstance().audit(UserSession.AuditAction.MANUAL_SERVER_ADD,
                                "Manual server added: " + server.getLabel()
                                + (server.getSshHost() != null ? " (" + server.getSshHost() + ")" : ""));
                    } catch (Exception ex) {
                        log.error("Failed to save vault", ex);
                        ToastNotification.error("Failed to save: " + ex.getMessage());
                    }
                }
            });
        }));

        // Edit server action — lock per-server so two admins editing the
        // same server don't silently overwrite each other's changes, but
        // two admins editing different servers can work in parallel.
        editBtn.setOnAction(e -> PermissionGuard.guard(editBtn, Permission.MANUAL_SERVER_MANAGE, "edit manual servers", () -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                Window serverEditOwner = root.getScene() != null ? root.getScene().getWindow() : null;
                String resourceId = "manual-server:" + (selected.getLabel() != null ? selected.getLabel() : "unknown");
                com.agency.mtacontrol.service.sync.ResourceLockService.Lease lease = null;
                if (com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) {
                    lease = com.agency.mtacontrol.ui.components.diagnostics.LockedEditGuard
                            .acquireOrPrompt(serverEditOwner, resourceId, 300,
                                    "server '" + selected.getLabel() + "'");
                    if (lease == null) return;
                }
                try {
                    AddManualServerDialog dialog = new AddManualServerDialog(vaultService, selected);
                    dialog.initOwner(root.getScene().getWindow());
                    dialog.showAndWait().ifPresent(updatedServer -> {
                        try {
                            vaultService.saveCurrentVaultAsync();
                            refreshAction.run();
                            ToastNotification.success("Server updated: " + updatedServer.getLabel());
                            UserSession.getInstance().audit(UserSession.AuditAction.MANUAL_SERVER_UPDATE,
                                    "Manual server updated: " + updatedServer.getLabel()
                                    + (updatedServer.getSshHost() != null ? " (" + updatedServer.getSshHost() + ")" : ""));
                        } catch (Exception ex) {
                            log.error("Failed to save vault", ex);
                            ToastNotification.error("Failed to save: " + ex.getMessage());
                        }
                    });
                } finally {
                    if (lease != null) lease.release();
                }
            }
        }));

        // Delete server action
        deleteBtn.setOnAction(e -> PermissionGuard.guard(deleteBtn, Permission.MANUAL_SERVER_MANAGE, "delete manual servers", () -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                if (ConfirmationDialog.showDeleteConfirmation(selected.getLabel())) {
                    Vault vault = vaultService.getCurrentVault();
                    if (vault != null) {
                        vault.getManualServers().remove(selected);
                        try {
                            vaultService.saveCurrentVaultAsync();
                            refreshAction.run();
                            ToastNotification.success("Server deleted: " + selected.getLabel());
                            UserSession.getInstance().audit(UserSession.AuditAction.MANUAL_SERVER_DELETE,
                                    "Manual server deleted: " + selected.getLabel());
                        } catch (Exception ex) {
                            log.error("Failed to save vault", ex);
                            ToastNotification.error("Failed to save: " + ex.getMessage());
                        }
                    }
                }
            }
        }));

        // Test connection action
        testBtn.setOnAction(e -> {
            Server selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                testManualServerConnection(selected, statusLabel);
            }
        });

        // Initial load
        refreshAction.run();

        VBox.setVgrow(table, Priority.ALWAYS);
        view.getChildren().addAll(titleBox, searchBar, statusLabel, actionBar, table);
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(50, titleBox, searchBar, actionBar, table).play();

        return view;
    }

    /**
     * Test SSH connection to a manual server.
     */
    private void testManualServerConnection(Server server, Label statusLabel) {
        statusLabel.setText("⏳ Testing connection to " + server.getLabel() + "...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.INFO);
        statusLabel.setVisible(true);
        statusLabel.setManaged(true);

        Task<Boolean> testTask = new Task<>() {
            @Override
            protected Boolean call() throws Exception {
                // Find SSH credentials for this server
                Vault vault = vaultService.getCurrentVault();
                if (vault == null) return false;

                Credentials.SshCredentials creds = vault.getVisibleCredentials().stream()
                        .filter(c -> c instanceof Credentials.SshCredentials)
                        .map(c -> (Credentials.SshCredentials) c)
                        .filter(c -> server.getId().equals(c.getServerId()))
                        .findFirst()
                        .orElse(null);

                if (creds == null) {
                    // Create temporary credentials from server data
                    creds = new Credentials.SshCredentials();
                    creds.setHost(server.getSshHost());
                    creds.setPort(server.getSshPort());
                    creds.setUsername(server.getSshUsername());
                    creds.setAuthType(server.getSshAuthType());
                }

                // Test connection using SSH service
                com.agency.mtacontrol.service.ssh.SshConnectionService sshService =
                        new com.agency.mtacontrol.service.ssh.SshConnectionService();
                com.agency.mtacontrol.service.ssh.SshConnectionService.ConnectionInfo result =
                        sshService.testConnection(creds);
                return result.connected;
            }
        };

        testTask.setOnSucceeded(event -> {
            boolean success = testTask.getValue();
            if (success) {
                server.setInstanceState(Server.Status.RUNNING);
                statusLabel.setText("✓ Connection successful to " + server.getLabel());
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.SUCCESS);
                ToastNotification.success("Connection successful: " + server.getLabel());
            } else {
                server.setInstanceState(Server.Status.UNREACHABLE);
                statusLabel.setText("✗ Connection failed to " + server.getLabel());
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                ToastNotification.error("Connection failed: " + server.getLabel());
            }
        });

        testTask.setOnFailed(event -> {
            server.setInstanceState(Server.Status.UNREACHABLE);
            Throwable ex = testTask.getException();
            statusLabel.setText("✗ Connection failed: " + (ex != null ? ex.getMessage() : "Unknown error"));
            com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
            log.error("SSH connection test failed", ex);
        });

        backgroundExecutor.submit(testTask);
    }

    /**
     * Show dialog to renew secondary IPs for selected instances.
     */
    private void showRenewIpsDialog(List<Server> instances, Label statusLabel, Runnable refreshAction) {
        // Step 1: Analyze instances
        statusLabel.setText("⏳ Analyzing instances...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.INFO);
        statusLabel.setVisible(true);
        statusLabel.setManaged(true);

        Task<com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow.RenewalAnalysis> analysisTask = new Task<>() {
            @Override
            protected com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow.RenewalAnalysis call() {
                AWSClientFactory factory = createActiveClientFactory();
                com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow workflow =
                        new com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow(factory);
                return workflow.analyzeForRenewal(instances);
            }
        };

        analysisTask.setOnSucceeded(event -> {
            com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow.RenewalAnalysis analysis = analysisTask.getValue();

            if (analysis.error != null) {
                statusLabel.setText("✗ Analysis failed: " + analysis.error);
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                return;
            }

            statusLabel.setVisible(false);
            statusLabel.setManaged(false);

            // Step 2: Show configuration dialog
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setTitle("Renew Secondary IPs");
            dialog.setHeaderText("Renew secondary IPs for " + analysis.totalInstances + " instance(s)");
            dialog.initOwner(contentArea.getScene().getWindow());
            dialog.setResizable(true);

            // Make dialog responsive
            dialog.getDialogPane().setMinWidth(550);
            dialog.getDialogPane().setMinHeight(450);
            dialog.getDialogPane().setPrefWidth(650);
            dialog.getDialogPane().setPrefHeight(550);
            dialog.getDialogPane().setMaxWidth(Double.MAX_VALUE);
            dialog.getDialogPane().setMaxHeight(Double.MAX_VALUE);

            VBox content = new VBox(12);
            content.setPadding(new Insets(16));
            content.setMaxWidth(Double.MAX_VALUE);
            VBox.setVgrow(content, Priority.ALWAYS);

            // Instance summary
            Label summaryLabel = new Label("Selected instances:");
            summaryLabel.getStyleClass().add("font-bold");

            StringBuilder instanceList = new StringBuilder();
            for (int i = 0; i < Math.min(analysis.instances.size(), 5); i++) {
                var inst = analysis.instances.get(i);
                String label = inst.instanceLabel != null ? inst.instanceLabel : inst.instanceId;
                instanceList.append("  • ").append(label);
                instanceList.append(" (").append(inst.currentSecondaryCount).append(" secondary IPs)\n");
            }
            if (analysis.instances.size() > 5) {
                instanceList.append("  ... and ").append(analysis.instances.size() - 5).append(" more\n");
            }

            Label instanceListLabel = new Label(instanceList.toString());
            instanceListLabel.getStyleClass().add("mono");

            // Current IP count
            Label currentCountLabel = new Label("Total current secondary IPs: " + analysis.totalSecondaryIps);
            currentCountLabel.getStyleClass().add("label-caption");

            // Separator
            Separator sep1 = new Separator();

            // Options section
            Label optionsLabel = new Label("Renewal Options:");
            optionsLabel.getStyleClass().add("font-bold");

            // Number of new IPs per instance
            HBox ipCountBox = new HBox(10);
            ipCountBox.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            Label ipCountLabel = new Label("New IPs per instance:");
            Spinner<Integer> ipCountSpinner = new Spinner<>(1, 50,
                    com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow.DEFAULT_NEW_IPS_COUNT, 1);
            ipCountSpinner.setEditable(true);
            ipCountSpinner.setPrefWidth(100);
            ipCountBox.getChildren().addAll(ipCountLabel, ipCountSpinner);

            // Keep existing private IPs option
            CheckBox keepPrivateIpsCheckbox = new CheckBox("Keep existing secondary private IPs (recommended)");
            keepPrivateIpsCheckbox.setSelected(true); // Default: keep existing private IPs
            Label keepPrivateIpsHint = new Label("When checked: only public Elastic IPs are renewed, private IPs stay the same.\n" +
                    "When unchecked: both private and public IPs are renewed.");
            keepPrivateIpsHint.getStyleClass().add("label-helper");
            keepPrivateIpsHint.setStyle("-fx-padding: 0 0 0 24;");
            keepPrivateIpsHint.setWrapText(true);

            // Disable IP count spinner when keeping private IPs
            keepPrivateIpsCheckbox.selectedProperty().addListener((obs, oldVal, newVal) -> {
                ipCountSpinner.setDisable(newVal);
                ipCountLabel.setDisable(newVal);
                if (newVal) {
                    ipCountLabel.setText("New IPs per instance: (using existing count)");
                } else {
                    ipCountLabel.setText("New IPs per instance:");
                }
            });
            ipCountSpinner.setDisable(true); // Initially disabled since checkbox is selected by default
            ipCountLabel.setDisable(true);
            ipCountLabel.setText("New IPs per instance: (using existing count)");

            // PTR check delay
            HBox delayBox = new HBox(10);
            delayBox.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            Label delayLabel = new Label("PTR check delay:");
            Spinner<Integer> delaySpinner = new Spinner<>(0, 300,
                    com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow.DEFAULT_PTR_CHECK_DELAY_SECONDS, 10);
            delaySpinner.setEditable(true);
            delaySpinner.setPrefWidth(100);
            Label delayUnit = new Label("seconds");
            delayBox.getChildren().addAll(delayLabel, delaySpinner, delayUnit);

            // Post-release delay (new option)
            HBox postReleaseBox = new HBox(10);
            postReleaseBox.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            Label postReleaseLabel = new Label("Post-release delay:");
            Spinner<Integer> postReleaseSpinner = new Spinner<>(0, 300,
                    com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow.DEFAULT_POST_RELEASE_DELAY_SECONDS, 10);
            postReleaseSpinner.setEditable(true);
            postReleaseSpinner.setPrefWidth(100);
            Label postReleaseUnit = new Label("seconds (prevents old IP re-allocation)");
            postReleaseUnit.getStyleClass().add("label-helper");
            postReleaseBox.getChildren().addAll(postReleaseLabel, postReleaseSpinner, postReleaseUnit);

            // Separator
            Separator sep2 = new Separator();

            // PTR options
            Label ptrOptionsLabel = new Label("PTR Record Options:");
            ptrOptionsLabel.getStyleClass().add("font-bold");

            RadioButton noPtrRb = new RadioButton("Don't set PTR records (faster)");
            RadioButton setPtrRb = new RadioButton("Set PTR records for new IPs");
            ToggleGroup ptrToggle = new ToggleGroup();
            noPtrRb.setToggleGroup(ptrToggle);
            setPtrRb.setToggleGroup(ptrToggle);
            noPtrRb.setSelected(true);

            // PTR configuration (shown when setPtrRb is selected)
            VBox ptrConfigBox = new VBox(8);
            ptrConfigBox.setPadding(new Insets(0, 0, 0, 24));
            ptrConfigBox.setVisible(false);
            ptrConfigBox.setManaged(false);

            Label ptrHint = new Label("PTR records will be configured using DeSec after IPs are allocated.");
            ptrHint.getStyleClass().add("label-helper");
            ptrHint.setWrapText(true);

            ptrConfigBox.getChildren().add(ptrHint);

            setPtrRb.selectedProperty().addListener((obs, oldVal, newVal) -> {
                ptrConfigBox.setVisible(newVal);
                ptrConfigBox.setManaged(newVal);
            });

            // Warning - update dynamically based on keepPrivateIps checkbox
            Label warningLabel = new Label();
            warningLabel.setWrapText(true);
            com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(warningLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.WARNING);

            // Update warning message based on checkbox
            Runnable updateWarning = () -> {
                if (keepPrivateIpsCheckbox.isSelected()) {
                    warningLabel.setText("\u2139 INFO: Only Elastic IPs will be renewed. Secondary private IPs will remain unchanged. " +
                            "DNS records pointing to old public IPs will need to be updated.");
                    com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(warningLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.INFO);
                } else {
                    warningLabel.setText("\u26A0 WARNING: All existing secondary IPs (both private and public) will be released and replaced with new ones. " +
                            "DNS records and configurations using old IPs will need to be updated.");
                    com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(warningLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.WARNING);
                }
            };
            updateWarning.run();
            keepPrivateIpsCheckbox.selectedProperty().addListener((obs, oldVal, newVal) -> updateWarning.run());

            content.getChildren().addAll(
                    summaryLabel, instanceListLabel, currentCountLabel,
                    sep1,
                    optionsLabel, ipCountBox, keepPrivateIpsCheckbox, keepPrivateIpsHint, delayBox, postReleaseBox,
                    sep2,
                    ptrOptionsLabel, noPtrRb, setPtrRb, ptrConfigBox,
                    warningLabel
            );

            dialog.getDialogPane().setContent(content);

            ButtonType renewType = new ButtonType("Renew IPs", ButtonBar.ButtonData.OK_DONE);
            ButtonType cancelType = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
            dialog.getDialogPane().getButtonTypes().addAll(renewType, cancelType);

            dialog.getDialogPane().lookupButton(renewType)
                    .setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 4; -fx-padding: 8 16;");

            dialog.showAndWait().ifPresent(result -> {
                if (result == renewType) {
                    int newIpsPerInstance = ipCountSpinner.getValue();
                    int ptrDelay = delaySpinner.getValue();
                    int postReleaseDelay = postReleaseSpinner.getValue();
                    boolean setPtr = setPtrRb.isSelected();
                    boolean keepPrivateIps = keepPrivateIpsCheckbox.isSelected();

                    // Execute renewal workflow
                    executeRenewIpsWorkflow(analysis.instances, newIpsPerInstance, setPtr, ptrDelay,
                            postReleaseDelay, keepPrivateIps, statusLabel, refreshAction);
                }
            });
        });

        analysisTask.setOnFailed(event -> {
            Throwable ex = analysisTask.getException();
            statusLabel.setText("✗ Analysis failed: " + ex.getMessage());
            com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
            log.error("Renewal analysis failed", ex);
        });

        backgroundExecutor.submit(analysisTask);
    }

    /**
     * Executes the IP renewal workflow with progress dialog.
     */
    private void executeRenewIpsWorkflow(List<com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow.InstanceRenewalInfo> instances,
                                          int newIpsPerInstance, boolean setPtrRecords, int ptrDelaySeconds,
                                          int postReleaseDelaySeconds, boolean keepPrivateIps, Label statusLabel, Runnable refreshAction) {
        // Progress dialog
        Dialog<Void> progressDialog = new Dialog<>();
        progressDialog.setTitle("Renewing IPs");
        progressDialog.setHeaderText("Renewing secondary IPs for " + instances.size() + " instance(s)");
        progressDialog.initOwner(contentArea.getScene().getWindow());
        progressDialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);
        progressDialog.setResizable(true);

        // Make dialog responsive
        progressDialog.getDialogPane().setMinWidth(550);
        progressDialog.getDialogPane().setMinHeight(450);
        progressDialog.getDialogPane().setPrefWidth(650);
        progressDialog.getDialogPane().setPrefHeight(550);
        progressDialog.getDialogPane().setMaxWidth(Double.MAX_VALUE);
        progressDialog.getDialogPane().setMaxHeight(Double.MAX_VALUE);

        VBox dialogContent = new VBox(12);
        dialogContent.setPadding(new Insets(16));
        dialogContent.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(dialogContent, Priority.ALWAYS);

        ProgressBar progressBar = new ProgressBar(0);
        progressBar.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(progressBar, Priority.ALWAYS);

        Label currentOpLabel = new Label("Starting...");
        currentOpLabel.getStyleClass().add("font-bold");
        currentOpLabel.setWrapText(true);
        currentOpLabel.setMaxWidth(Double.MAX_VALUE);

        TextArea detailsArea = new TextArea();
        detailsArea.setEditable(false);
        detailsArea.setPrefRowCount(12);
        detailsArea.setWrapText(true);
        detailsArea.setStyle("-fx-font-family: monospace; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");
        detailsArea.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(detailsArea, Priority.ALWAYS);

        Label statsLabel = new Label("Released: 0 | Allocated: 0 | Failed: 0");
        statsLabel.getStyleClass().add("text-neutral-dark");
        statsLabel.setWrapText(true);
        statsLabel.setMaxWidth(Double.MAX_VALUE);

        dialogContent.getChildren().addAll(currentOpLabel, progressBar, statsLabel, new Label("Details:"), detailsArea);

        progressDialog.getDialogPane().setContent(dialogContent);
        progressDialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        progressDialog.getDialogPane().lookupButton(ButtonType.CANCEL).setDisable(true);

        progressDialog.show();

        StringBuilder logBuilder = new StringBuilder();

        // Execute workflow
        Task<com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow.RenewalResult> task = new Task<>() {
            @Override
            protected com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow.RenewalResult call() {
                AWSClientFactory factory = createActiveClientFactory();
                com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow workflow =
                        new com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow(factory);

                return workflow.executeRenewal(instances, newIpsPerInstance, setPtrRecords,
                        null, null, ptrDelaySeconds, postReleaseDelaySeconds, keepPrivateIps,
                        (message, current, total) -> {
                            Platform.runLater(() -> {
                                double progress = total > 0 ? (double) current / total : 0;
                                progressBar.setProgress(progress);
                                currentOpLabel.setText(message);

                                String timestamp = java.time.LocalTime.now().format(
                                        java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"));
                                logBuilder.append("[").append(timestamp).append("] ").append(message).append("\n");
                                detailsArea.setText(logBuilder.toString());
                                detailsArea.setScrollTop(Double.MAX_VALUE);
                            });
                        }
                );
            }
        };

        task.setOnSucceeded(event -> {
            com.agency.mtacontrol.service.cloud.RenewPublicIpsWorkflow.RenewalResult result = task.getValue();

            Platform.runLater(() -> {
                progressBar.setProgress(1.0);
                progressDialog.getDialogPane().lookupButton(ButtonType.CANCEL).setDisable(false);
                ((Button) progressDialog.getDialogPane().lookupButton(ButtonType.CANCEL)).setText("Close");

                statsLabel.setText("Released: " + result.totalReleasedIps +
                        " | Allocated: " + result.totalNewIps +
                        " | Failed: " + result.failedInstances);

                if (result.isSuccess()) {
                    currentOpLabel.setText("✓ IP renewal completed successfully!");
                    currentOpLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + AppTheme.SUCCESS_DARK + ";");
                    logBuilder.append("\n=== COMPLETED SUCCESSFULLY ===\n");
                    logBuilder.append(result.getSummary());

                    // If PTR setting was requested, show PTR dialog for new IPs
                    if (setPtrRecords && !result.ipsNeedingPtr.isEmpty()) {
                        logBuilder.append("\n\n⚠ PTR records need to be set for new IPs.\n");
                        logBuilder.append("Click 'Set PTR' to configure PTR records.\n");

                        Button setPtrBtn = new Button("Set PTR Records");
                        setPtrBtn.setStyle("-fx-background-color: " + AppTheme.WARNING + "; -fx-text-fill: white;");
                        setPtrBtn.setOnAction(e -> {
                            progressDialog.close();
                            showSetPtrDialog(result.ipsNeedingPtr, refreshAction);
                        });

                        dialogContent.getChildren().add(setPtrBtn);
                    }
                } else {
                    currentOpLabel.setText("⚠ IP renewal completed with errors");
                    currentOpLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + AppTheme.WARNING + ";");
                    logBuilder.append("\n=== COMPLETED WITH ERRORS ===\n");
                    logBuilder.append(result.getSummary());
                }

                detailsArea.setText(logBuilder.toString());
                detailsArea.setScrollTop(Double.MAX_VALUE);

                // Refresh instances after dialog closes
                progressDialog.setOnHidden(e -> refreshAction.run());
            });
        });

        task.setOnFailed(event -> {
            Throwable ex = task.getException();
            Platform.runLater(() -> {
                progressBar.setProgress(1.0);
                currentOpLabel.setText("✗ Renewal failed: " + ex.getMessage());
                currentOpLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + AppTheme.DANGER + ";");
                progressDialog.getDialogPane().lookupButton(ButtonType.CANCEL).setDisable(false);
                ((Button) progressDialog.getDialogPane().lookupButton(ButtonType.CANCEL)).setText("Close");

                logBuilder.append("\n=== FAILED ===\n");
                logBuilder.append(ex.getMessage());
                detailsArea.setText(logBuilder.toString());
            });
            log.error("IP renewal failed", ex);
        });

        backgroundExecutor.submit(task);
    }

    /**
     * Copy Elastic IPs with their PTR records to clipboard.
     * Format: publicIP|privateIP|ptrRecord
     */
    private void copyElasticIpsWithPtr(List<IpAllocation> ips) {
        StringBuilder sb = new StringBuilder();
        int countWithPtr = 0;
        int countTotal = 0;

        for (IpAllocation ip : ips) {
            countTotal++;
            String ptr = (ip.getReverseDnsRecord() != null && !ip.getReverseDnsRecord().isEmpty())
                    ? ip.getReverseDnsRecord() : "(no PTR)";
            if (ip.getReverseDnsRecord() != null && !ip.getReverseDnsRecord().isEmpty()) {
                countWithPtr++;
            }
            String privateIp = ip.getPrivateIp() != null ? ip.getPrivateIp() : "-";
            sb.append(ip.getPublicIp()).append("|").append(privateIp).append("|").append(ptr).append("\n");
        }

        String result = sb.toString().trim();

        // Show result dialog
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Elastic IPs & PTR Records");
        dialog.setHeaderText(countTotal + " IPs (" + countWithPtr + " with PTR)");
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));
        content.setPrefWidth(600);
        content.setPrefHeight(400);

        Label formatLabel = new Label("Format: publicIP|privateIP|ptrRecord");
        formatLabel.getStyleClass().add("label-helper");

        TextArea textArea = new TextArea(result);
        textArea.setEditable(false);
        textArea.setStyle("-fx-font-family: 'Monospace'; -fx-font-size: " + (int)AppTheme.FONT_SM + "px; " +
                "-fx-control-inner-background: #1E1E2E; -fx-text-fill: #CDD6F4;");
        VBox.setVgrow(textArea, Priority.ALWAYS);

        // Copy button
        Button copyBtn = new Button("Copy to Clipboard");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(13);
        copyIcon.setIconColor(Color.WHITE);
        copyBtn.setGraphic(copyIcon);
        copyBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-padding: 8 18; " +
                "-fx-background-radius: 6; -fx-cursor: hand;");
        int finalCountTotal = countTotal;
        copyBtn.setOnAction(ev -> {
            javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(result);
            clipboard.setContent(cc);
            ToastNotification.success("Copied " + finalCountTotal + " IPs to clipboard");
        });

        HBox btnBox = new HBox(copyBtn);
        btnBox.setAlignment(Pos.CENTER_RIGHT);

        content.getChildren().addAll(formatLabel, textArea, btnBox);
        dialog.getDialogPane().setContent(content);
        dialog.showAndWait();
    }

    /**
     * Reset PTR records for selected IPs as a background operation.
     * Shows in Operation Center with progress tracking.
     */
    private void resetPtrForSelectedIps(List<IpAllocation> selectedIps, Label statusLabel, Runnable refreshAction) {
        // Filter IPs that have PTR records
        List<IpAllocation> ipsWithPtr = selectedIps.stream()
                .filter(ip -> ip.getReverseDnsRecord() != null && !ip.getReverseDnsRecord().isEmpty())
                .collect(java.util.stream.Collectors.toList());

        if (ipsWithPtr.isEmpty()) {
            DialogUtils.showInfo("No PTR Records", "No PTR records to reset",
                    "The selected IP(s) don't have PTR (reverse DNS) records configured.\n\n" +
                    "To set PTR records, use the 'Set PTR' button first.");
            return;
        }

        // Confirmation dialog
        String ipList = ipsWithPtr.stream()
                .limit(5)
                .map(ip -> "  \u2022 " + ip.getPublicIp() + " \u2192 " + ip.getReverseDnsRecord())
                .collect(java.util.stream.Collectors.joining("\n"));
        String message = "This will remove the PTR (reverse DNS) records from the selected Elastic IPs.\n\n" +
                "IPs affected:\n" + ipList +
                (ipsWithPtr.size() > 5 ? "\n  ... and " + (ipsWithPtr.size() - 5) + " more" : "");

        ConfirmationDialog resetDialog = new ConfirmationDialog(
                "Reset PTR for " + ipsWithPtr.size() + " IP(s)?", message,
                ConfirmationDialog.ConfirmationType.DANGER, "Reset PTR", "Cancel");
        resetDialog.showAndWait().ifPresent(confirmed -> {
            if (!confirmed) return;

            // Create Operation for tracking
            OperationManager.Operation operation = new OperationManager.Operation(
                    "Reset PTR — " + ipsWithPtr.size() + " IPs", OperationManager.OperationType.PTR_MANAGEMENT);
            operation.setStatus(OperationManager.OperationStatus.RUNNING);
            operation.setMessage("Starting PTR reset...");
            operation.setProgress(0);
            OperationManager.getInstance().addOperation(operation);

            // Execute in background
            java.util.concurrent.Future<?> future = backgroundExecutor.submit(() -> {
                try {
                    AWSClientFactory factory = createActiveClientFactory();
                    AWSNetworkService networkService = new AWSNetworkService(factory);

                    int total = ipsWithPtr.size();
                    int success = 0;
                    int failed = 0;

                    for (int i = 0; i < ipsWithPtr.size(); i++) {
                        if (operation.isCancellationRequested()) {
                            operation.setEndTime(java.time.LocalDateTime.now());
                            operation.setStatus(OperationManager.OperationStatus.CANCELLED);
                            operation.setMessage("Cancelled after " + success + "/" + total + " resets");
                            return;
                        }

                        IpAllocation ip = ipsWithPtr.get(i);
                        operation.setMessage("Resetting PTR for " + ip.getPublicIp() + "...");
                        operation.setProgress((int) ((i * 100.0) / total));

                        try {
                            networkService.resetReverseDns(ip.getAllocationId());
                            success++;
                            operation.addLog("✓ Reset PTR: " + ip.getPublicIp());
                        } catch (Exception e) {
                            failed++;
                            operation.addError(ip.getPublicIp() + ": " + e.getMessage());
                            operation.addLog("✗ Failed: " + ip.getPublicIp() + " - " + e.getMessage());
                        }

                        // Rate limiting
                        Thread.sleep(200);
                    }

                    operation.setProgress(100);
                    operation.setEndTime(java.time.LocalDateTime.now());

                    int finalSuccess = success;
                    int finalFailed = failed;
                    if (failed == 0) {
                        operation.setStatus(OperationManager.OperationStatus.COMPLETED);
                        operation.setMessage("Reset " + success + "/" + total + " PTR records");
                        Platform.runLater(() -> {
                            ToastNotification.success("Reset " + finalSuccess + " PTR records");
                            refreshAction.run();
                        });
                    } else {
                        operation.setStatus(OperationManager.OperationStatus.FAILED);
                        operation.setMessage("Reset " + success + "/" + total + " | Failed: " + failed);
                        Platform.runLater(() -> {
                            ToastNotification.warning("Reset " + finalSuccess + "/" + total + " PTR records (" + finalFailed + " failed)");
                            refreshAction.run();
                        });
                    }

                } catch (Exception e) {
                    log.error("PTR reset failed", e);
                    operation.setEndTime(java.time.LocalDateTime.now());
                    operation.setStatus(OperationManager.OperationStatus.FAILED);
                    operation.setMessage("Error: " + e.getMessage());
                    operation.addError(e.getMessage());
                    Platform.runLater(() -> ToastNotification.error("PTR reset failed: " + e.getMessage()));
                }
            });
            operation.setOnCancel(() -> future.cancel(true));

            // Show in Operation Center
            OperationCenterPanel.expandPanel();
            ToastNotification.info("PTR reset started — see Operation Center", 5000, OperationCenterPanel::expandPanel);
        });
    }

    /**
     * Show notification history dialog.
     */
    private void showNotificationHistory() {
        // Slide-out drawer overlayed on the main content area
        NotificationDrawer drawer = new NotificationDrawer();
        drawer.show(contentArea);
    }

    /**
     * Show dialog to set PTR records for selected Elastic IPs using DeSec.
     * Uses the new professional SetPtrDialog component with background operation support.
     */
    private void showSetPtrDialog(List<IpAllocation> selectedIps, Runnable onComplete) {
        SetPtrDialog dialog = new SetPtrDialog(
                vaultService,
                awsSessionManager,
                selectedIps,
                contentArea.getScene().getWindow(),
                onComplete
        );
        dialog.showAndWait();
    }

    private void showIpHistory(String publicIp) {
        if (!com.agency.mtacontrol.service.db.DatabaseService.getInstance().isInitialized()) {
            ToastNotification.warning("Database not available");
            return;
        }

        List<com.agency.mtacontrol.service.db.IpEventRepository.IpEvent> events =
            com.agency.mtacontrol.service.db.DatabaseService.getInstance().ipEvents().findByIp(publicIp, 50);

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("IP History: " + publicIp);
        dialog.initOwner(contentArea.getScene().getWindow());

        VBox content = new VBox(12);
        content.setPadding(new Insets(20));
        content.getStyleClass().add("bg-primary");

        Label title = new Label("History for " + publicIp);
        title.getStyleClass().addAll("label-subtitle", "mono");

        if (events.isEmpty()) {
            Label empty = new Label("No history found for this IP");
            empty.getStyleClass().add("label-helper");
            content.getChildren().addAll(title, empty);
        } else {
            Label count = new Label(events.size() + " events");
            count.getStyleClass().add("label-caption");

            // Use TimelineView for chronological display
            com.agency.mtacontrol.ui.components.TimelineView timeline = new com.agency.mtacontrol.ui.components.TimelineView();
            timeline.setPrefHeight(360);
            java.util.List<com.agency.mtacontrol.ui.components.TimelineView.Entry> entries = new java.util.ArrayList<>();
            for (com.agency.mtacontrol.service.db.IpEventRepository.IpEvent event : events) {
                String eventType = event.eventType != null ? event.eventType.replace("_", " ") : "Event";
                String details = event.details != null ? event.details : "";
                java.time.LocalDateTime ts = event.timestamp != null ? event.timestamp : java.time.LocalDateTime.now();
                // Choose timeline entry type based on event keywords
                com.agency.mtacontrol.ui.components.TimelineView.Type type;
                String upper = eventType.toUpperCase();
                if (upper.contains("FAIL") || upper.contains("ERROR") || upper.contains("RELEASE")) {
                    type = com.agency.mtacontrol.ui.components.TimelineView.Type.ERROR;
                } else if (upper.contains("SUCCESS") || upper.contains("ASSOC") || upper.contains("ALLOCAT")) {
                    type = com.agency.mtacontrol.ui.components.TimelineView.Type.SUCCESS;
                } else if (upper.contains("WARN")) {
                    type = com.agency.mtacontrol.ui.components.TimelineView.Type.WARNING;
                } else {
                    type = com.agency.mtacontrol.ui.components.TimelineView.Type.INFO;
                }
                entries.add(new com.agency.mtacontrol.ui.components.TimelineView.Entry(eventType, details, ts, type));
            }
            timeline.setEntries(entries);

            content.getChildren().addAll(title, count, timeline);
        }

        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.getDialogPane().setPrefWidth(500);
        dialog.showAndWait();
    }

    /**
     * Legacy show dialog method - kept for reference.
     * @deprecated Use {@link SetPtrDialog} instead.
     */
    @Deprecated
    private void showSetPtrDialogLegacy(List<IpAllocation> selectedIps, Runnable onComplete) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Set PTR Records");
        dialog.setHeaderText("Configure reverse DNS (PTR) for " + selectedIps.size() + " Elastic IP(s)");
        dialog.initOwner(contentArea.getScene().getWindow());
        dialog.setResizable(true);

        // Make dialog responsive
        dialog.getDialogPane().setMinWidth(600);
        dialog.getDialogPane().setMinHeight(500);
        dialog.getDialogPane().setPrefWidth(700);
        dialog.getDialogPane().setPrefHeight(650);
        dialog.getDialogPane().setMaxWidth(Double.MAX_VALUE);
        dialog.getDialogPane().setMaxHeight(Double.MAX_VALUE);

        // Dialog content with responsive sizing
        VBox content = new VBox(12);
        content.setPadding(new Insets(16));
        content.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(content, Priority.ALWAYS);

        // DNS Provider selection
        HBox providerBox = new HBox(12);
        providerBox.setAlignment(Pos.CENTER_LEFT);
        Label providerLabel = new Label("DNS Provider:");
        providerLabel.setMinWidth(110);
        ComboBox<String> providerCombo = new ComboBox<>();
        providerCombo.getItems().addAll("DeSec", "Cloudflare", "Namecheap", "GoDaddy");
        providerCombo.setValue("DeSec");
        providerCombo.setPrefWidth(200);
        providerBox.getChildren().addAll(providerLabel, providerCombo);

        // Account selection (responsive)
        HBox accountBox = new HBox(12);
        accountBox.setAlignment(Pos.CENTER_LEFT);
        accountBox.setMaxWidth(Double.MAX_VALUE);
        Label accountLabel = new Label("Account:");
        accountLabel.setMinWidth(110);
        ComboBox<String> accountCombo = new ComboBox<>();
        accountCombo.setMaxWidth(Double.MAX_VALUE);
        accountCombo.setPromptText("Select an account");
        HBox.setHgrow(accountCombo, Priority.ALWAYS);
        accountBox.getChildren().addAll(accountLabel, accountCombo);

        // Domain selection (for DeSec)
        VBox domainSection = new VBox(8);

        HBox domainTypeBox = new HBox(12);
        domainTypeBox.setAlignment(Pos.CENTER_LEFT);
        Label domainTypeLabel = new Label("Domain:");
        domainTypeLabel.setMinWidth(110);
        ToggleGroup domainToggle = new ToggleGroup();
        RadioButton useExistingRb = new RadioButton("Use existing domain");
        useExistingRb.setToggleGroup(domainToggle);
        useExistingRb.setSelected(true);
        RadioButton createNewRb = new RadioButton("Create new domain");
        createNewRb.setToggleGroup(domainToggle);
        domainTypeBox.getChildren().addAll(domainTypeLabel, useExistingRb, createNewRb);

        // Existing domain combo (responsive)
        HBox existingDomainBox = new HBox(12);
        existingDomainBox.setAlignment(Pos.CENTER_LEFT);
        existingDomainBox.setMaxWidth(Double.MAX_VALUE);
        Label existingDomainLabel = new Label("");
        existingDomainLabel.setMinWidth(110);
        ComboBox<String> existingDomainCombo = new ComboBox<>();
        existingDomainCombo.setMaxWidth(Double.MAX_VALUE);
        existingDomainCombo.setPromptText("Select existing domain");
        HBox.setHgrow(existingDomainCombo, Priority.ALWAYS);
        existingDomainBox.getChildren().addAll(existingDomainLabel, existingDomainCombo);

        // New domain text field (responsive)
        HBox newDomainBox = new HBox(12);
        newDomainBox.setAlignment(Pos.CENTER_LEFT);
        newDomainBox.setMaxWidth(Double.MAX_VALUE);
        Label newDomainLabel = new Label("");
        newDomainLabel.setMinWidth(110);
        TextField newDomainField = new TextField();
        newDomainField.setPromptText("e.g., mymail (will be mymail.dedyn.io)");
        newDomainField.setMaxWidth(Double.MAX_VALUE);
        newDomainField.setDisable(true);
        HBox.setHgrow(newDomainField, Priority.ALWAYS);
        newDomainBox.getChildren().addAll(newDomainLabel, newDomainField);

        Label domainNote = new Label("Note: Free DeSec accounts allow only 1 domain. Creating a new domain will delete the existing one.");
        domainNote.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + AppTheme.DANGER + ";");
        domainNote.setWrapText(true);
        domainNote.setVisible(false);
        domainNote.setManaged(false);

        domainSection.getChildren().addAll(domainTypeBox, existingDomainBox, newDomainBox, domainNote);

        // Toggle between existing and new domain
        useExistingRb.selectedProperty().addListener((obs, old, val) -> {
            existingDomainCombo.setDisable(!val);
            newDomainField.setDisable(val);
            domainNote.setVisible(!val && !existingDomainCombo.getItems().isEmpty());
            domainNote.setManaged(!val && !existingDomainCombo.getItems().isEmpty());
        });

        // Hostname pattern (responsive)
        HBox patternBox = new HBox(12);
        patternBox.setAlignment(Pos.CENTER_LEFT);
        patternBox.setMaxWidth(Double.MAX_VALUE);
        Label patternLabel = new Label("Hostname Pattern:");
        patternLabel.setMinWidth(110);
        TextField patternField = new TextField("mail-{ip_last}");
        patternField.setPromptText("e.g., mail-{ip_last} or server{index}");
        patternField.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(patternField, Priority.ALWAYS);
        patternBox.getChildren().addAll(patternLabel, patternField);

        // Pattern help text
        Label patternHelp = new Label("Patterns: {ip} = full IP (1-2-3-4), {ip_last} = last octet, {index} = sequence number");
        patternHelp.getStyleClass().add("label-helper");
        patternHelp.setWrapText(true);
        patternHelp.setMaxWidth(Double.MAX_VALUE);

        // Number of IPs to add to DeSec option
        HBox ipCountBox = new HBox(12);
        ipCountBox.setAlignment(Pos.CENTER_LEFT);
        Label ipCountLabel = new Label("IPs to add to DNS:");
        ipCountLabel.setMinWidth(110);
        Spinner<Integer> ipCountSpinner = new Spinner<>(1, selectedIps.size(), Math.min(3, selectedIps.size()), 1);
        ipCountSpinner.setEditable(true);
        ipCountSpinner.setPrefWidth(100);
        ipCountSpinner.getEditor().textProperty().addListener((obs, oldVal, newVal) -> {
            if (!newVal.matches("\\d*")) {
                ipCountSpinner.getEditor().setText(oldVal);
            }
        });
        Label ipCountUnit = new Label("IP(s)");
        ipCountUnit.getStyleClass().add("text-neutral-dark");
        Label ipCountHelp = new Label("(Number of Elastic IPs to add to DeSec domain before setting PTR)");
        ipCountHelp.getStyleClass().add("label-helper");
        ipCountHelp.setWrapText(true);
        ipCountHelp.setMaxWidth(Double.MAX_VALUE);
        ipCountBox.getChildren().addAll(ipCountLabel, ipCountSpinner, ipCountUnit);

        // DNS Propagation Delay option
        HBox propagationBox = new HBox(12);
        propagationBox.setAlignment(Pos.CENTER_LEFT);
        Label propagationLabel = new Label("DNS Propagation:");
        propagationLabel.setMinWidth(110);
        Spinner<Integer> propagationSpinner = new Spinner<>(0, 300, 60, 10);
        propagationSpinner.setEditable(true);
        propagationSpinner.setPrefWidth(100);
        // Allow manual input
        propagationSpinner.getEditor().textProperty().addListener((obs, oldVal, newVal) -> {
            if (!newVal.matches("\\d*")) {
                propagationSpinner.getEditor().setText(oldVal);
            }
        });
        Label propagationUnit = new Label("seconds");
        propagationUnit.getStyleClass().add("text-neutral-dark");
        Label propagationHelp = new Label("(AWS requires A record to propagate before setting PTR)");
        propagationHelp.getStyleClass().add("label-helper");
        propagationBox.getChildren().addAll(propagationLabel, propagationSpinner, propagationUnit);

        // Hostname Mode option
        HBox hostnameModeBox = new HBox(12);
        hostnameModeBox.setAlignment(Pos.CENTER_LEFT);
        Label hostnameModeLabel = new Label("Hostname Mode:");
        hostnameModeLabel.setMinWidth(110);
        ComboBox<String> hostnameModeCombo = new ComboBox<>();
        hostnameModeCombo.getItems().addAll(
            "Single hostname (all IPs share one)",
            "Unique hostname per IP (recommended)"
        );
        hostnameModeCombo.setValue("Unique hostname per IP (recommended)");
        hostnameModeCombo.setPrefWidth(250);
        hostnameModeBox.getChildren().addAll(hostnameModeLabel, hostnameModeCombo);

        Label hostnameModeHelp = new Label("Single: mail.domain.io → all IPs | Unique: mail-1.domain.io, mail-2.domain.io, etc.");
        hostnameModeHelp.getStyleClass().add("label-helper");
        hostnameModeHelp.setWrapText(true);

        // Preview table (responsive)
        Label previewLabel = new Label("Preview:");
        previewLabel.getStyleClass().add("font-bold");

        TableView<PtrPreviewRow> previewTable = new TableView<>();
        previewTable.setMinHeight(150);
        previewTable.setPrefHeight(200);
        previewTable.setMaxHeight(Double.MAX_VALUE);
        previewTable.setMaxWidth(Double.MAX_VALUE);
        previewTable.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        TableColumn<PtrPreviewRow, String> ipCol = new TableColumn<>("IP Address");
        ipCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().ip));
        ipCol.setMinWidth(120);
        ipCol.setPrefWidth(150);

        TableColumn<PtrPreviewRow, String> hostnameCol = new TableColumn<>("Hostname (PTR)");
        hostnameCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().hostname));
        hostnameCol.setMinWidth(200);
        hostnameCol.setPrefWidth(350);

        previewTable.getColumns().addAll(ipCol, hostnameCol);
        VBox.setVgrow(previewTable, Priority.ALWAYS);

        // Store selected credentials
        final com.agency.mtacontrol.model.Credentials[] selectedCredentials = {null};
        final String[] selectedDomain = {""};

        // Load accounts based on provider
        Runnable loadAccounts = () -> {
            accountCombo.getItems().clear();
            existingDomainCombo.getItems().clear();
            selectedCredentials[0] = null;
            String provider = providerCombo.getValue();

            com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
            if (vault != null && vault.getVisibleCredentials() != null) {
                for (com.agency.mtacontrol.model.Credentials cred : vault.getVisibleCredentials()) {
                    if ("DeSec".equals(provider) && cred instanceof com.agency.mtacontrol.model.Credentials.DesecCredentials) {
                        accountCombo.getItems().add(cred.getLabel());
                    } else if ("Cloudflare".equals(provider) && cred instanceof com.agency.mtacontrol.model.Credentials.CloudflareCredentials) {
                        accountCombo.getItems().add(cred.getLabel());
                    } else if ("Namecheap".equals(provider) && cred instanceof com.agency.mtacontrol.model.Credentials.NamecheapCredentials) {
                        accountCombo.getItems().add(cred.getLabel());
                    } else if ("GoDaddy".equals(provider) && cred instanceof com.agency.mtacontrol.model.Credentials.GodaddyCredentials) {
                        accountCombo.getItems().add(cred.getLabel());
                    }
                }
            }

            // Show/hide DeSec domain section
            boolean isDesec = "DeSec".equals(provider);
            domainSection.setVisible(isDesec);
            domainSection.setManaged(isDesec);

            if (accountCombo.getItems().isEmpty()) {
                accountCombo.setPromptText("No " + provider + " accounts configured");
            } else {
                accountCombo.setPromptText("Select an account");
                if (accountCombo.getItems().size() == 1) {
                    accountCombo.getSelectionModel().selectFirst();
                }
            }
        };

        // Load domains when account is selected
        accountCombo.valueProperty().addListener((obs, old, val) -> {
            if (val == null) return;
            existingDomainCombo.getItems().clear();
            selectedCredentials[0] = null;

            String provider = providerCombo.getValue();
            com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
            if (vault != null && vault.getVisibleCredentials() != null) {
                for (com.agency.mtacontrol.model.Credentials cred : vault.getVisibleCredentials()) {
                    if (val.equals(cred.getLabel())) {
                        selectedCredentials[0] = cred;

                        if ("DeSec".equals(provider) && cred instanceof com.agency.mtacontrol.model.Credentials.DesecCredentials) {
                            com.agency.mtacontrol.model.Credentials.DesecCredentials desecCred =
                                    (com.agency.mtacontrol.model.Credentials.DesecCredentials) cred;

                            // Load domains from DeSec API
                            loadDesecDomains(desecCred.getApiToken(), existingDomainCombo, domainNote);
                        }
                        break;
                    }
                }
            }
        });

        providerCombo.valueProperty().addListener((obs, old, val) -> loadAccounts.run());

        // Update preview when selections change
        Runnable updatePreview = () -> {
            previewTable.getItems().clear();
            String pattern = patternField.getText().trim();
            String domain = "";

            if ("DeSec".equals(providerCombo.getValue())) {
                if (useExistingRb.isSelected() && existingDomainCombo.getValue() != null) {
                    domain = existingDomainCombo.getValue();
                } else if (createNewRb.isSelected() && !newDomainField.getText().trim().isEmpty()) {
                    String newDom = newDomainField.getText().trim();
                    domain = newDom.endsWith(".dedyn.io") ? newDom : newDom + ".dedyn.io";
                }
            } else if (selectedCredentials[0] instanceof com.agency.mtacontrol.model.Credentials.CloudflareCredentials) {
                com.agency.mtacontrol.model.Credentials.CloudflareCredentials cf =
                        (com.agency.mtacontrol.model.Credentials.CloudflareCredentials) selectedCredentials[0];
                domain = cf.getZoneName() != null ? cf.getZoneName() : "example.com";
            }

            selectedDomain[0] = domain;

            if (domain.isEmpty() || pattern.isEmpty()) {
                return;
            }

            int index = 1;
            for (IpAllocation ip : selectedIps) {
                String hostname = generateHostnameFromPattern(ip.getPublicIp(), pattern, domain, index);
                previewTable.getItems().add(new PtrPreviewRow(ip.getPublicIp(), hostname));
                index++;
            }
        };

        existingDomainCombo.valueProperty().addListener((obs, old, val) -> updatePreview.run());
        newDomainField.textProperty().addListener((obs, old, val) -> updatePreview.run());
        patternField.textProperty().addListener((obs, old, val) -> updatePreview.run());
        domainToggle.selectedToggleProperty().addListener((obs, old, val) -> updatePreview.run());

        // Initial load
        loadAccounts.run();

        content.getChildren().addAll(providerBox, accountBox, domainSection, patternBox, patternHelp,
                ipCountBox, ipCountHelp, propagationBox, propagationHelp,
                hostnameModeBox, hostnameModeHelp, previewLabel, previewTable);

        // Buttons
        ButtonType createBtn = new ButtonType("Set PTR Records", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(createBtn, cancelBtn);
        dialog.getDialogPane().setContent(content);

        Node createButton = dialog.getDialogPane().lookupButton(createBtn);
        createButton.getStyleClass().add("primary-button");

        // Validation
        Runnable validateForm = () -> {
            boolean valid = selectedCredentials[0] != null && !patternField.getText().trim().isEmpty();

            if ("DeSec".equals(providerCombo.getValue())) {
                if (useExistingRb.isSelected()) {
                    valid = valid && existingDomainCombo.getValue() != null;
                } else {
                    valid = valid && !newDomainField.getText().trim().isEmpty();
                }
            }

            createButton.setDisable(!valid);
        };

        accountCombo.valueProperty().addListener((obs, old, val) -> validateForm.run());
        existingDomainCombo.valueProperty().addListener((obs, old, val) -> validateForm.run());
        newDomainField.textProperty().addListener((obs, old, val) -> validateForm.run());
        patternField.textProperty().addListener((obs, old, val) -> validateForm.run());
        domainToggle.selectedToggleProperty().addListener((obs, old, val) -> validateForm.run());

        validateForm.run();

        dialog.setResultConverter(buttonType -> {
            if (buttonType == createBtn && selectedCredentials[0] != null) {
                String provider = providerCombo.getValue();
                String pattern = patternField.getText().trim();
                String domain = selectedDomain[0];
                boolean createNewDomain = createNewRb.isSelected();
                String newDomainName = newDomainField.getText().trim();

                // Get IP count from spinner (handle manual input)
                int ipCount;
                try {
                    ipCount = Integer.parseInt(ipCountSpinner.getEditor().getText().trim());
                } catch (NumberFormatException e) {
                    ipCount = ipCountSpinner.getValue();
                }

                // Get propagation delay from spinner (handle manual input)
                int propagationDelay;
                try {
                    propagationDelay = Integer.parseInt(propagationSpinner.getEditor().getText().trim());
                } catch (NumberFormatException e) {
                    propagationDelay = propagationSpinner.getValue();
                }

                // Get hostname mode
                boolean useUniqueHostnames = hostnameModeCombo.getValue().contains("Unique");

                // Add ALL selected IPs to DeSec A record
                List<IpAllocation> ipsToAddToDns = selectedIps;

                if ("DeSec".equals(provider) && selectedCredentials[0] instanceof com.agency.mtacontrol.model.Credentials.DesecCredentials) {
                    com.agency.mtacontrol.model.Credentials.DesecCredentials desecCred =
                            (com.agency.mtacontrol.model.Credentials.DesecCredentials) selectedCredentials[0];

                    if (createNewDomain) {
                        // Create new domain first, then set PTR
                        executeDesecPtrWithNewDomain(ipsToAddToDns, selectedIps, desecCred, newDomainName, pattern, propagationDelay, useUniqueHostnames, onComplete);
                    } else {
                        // Use existing domain
                        String domainName = domain.replace(".dedyn.io", "");
                        executePtrCreation(ipsToAddToDns, selectedIps, desecCred, domainName, pattern, domain, propagationDelay, useUniqueHostnames, onComplete);
                    }
                } else {
                    showError("PTR record setting is currently only supported for DeSec.");
                }
            }
            return null;
        });

        dialog.showAndWait();
    }

    /**
     * Load domains from DeSec account.
     */
    private void loadDesecDomains(String apiToken, ComboBox<String> domainCombo, Label warningLabel) {
        javafx.concurrent.Task<List<String>> task = new javafx.concurrent.Task<>() {
            @Override
            protected List<String> call() throws Exception {
                com.agency.mtacontrol.service.dns.DesecAccountManager manager =
                        new com.agency.mtacontrol.service.dns.DesecAccountManager();
                List<com.agency.mtacontrol.service.dns.DesecAccountManager.DomainInfo> domains =
                        manager.listDomains(apiToken);
                return domains.stream().map(d -> d.name).collect(java.util.stream.Collectors.toList());
            }
        };

        task.setOnSucceeded(e -> {
            Platform.runLater(() -> {
                List<String> domains = task.getValue();
                domainCombo.getItems().clear();
                domainCombo.getItems().addAll(domains);

                if (!domains.isEmpty()) {
                    domainCombo.getSelectionModel().selectFirst();
                    warningLabel.setVisible(true);
                    warningLabel.setManaged(true);
                } else {
                    domainCombo.setPromptText("No domains found");
                    warningLabel.setVisible(false);
                    warningLabel.setManaged(false);
                }
            });
        });

        task.setOnFailed(e -> {
            Platform.runLater(() -> {
                domainCombo.setPromptText("Failed to load domains");
                log.error("Failed to load DeSec domains", task.getException());
            });
        });

        backgroundExecutor.submit(task);
    }

    /**
     * Execute PTR creation with new domain creation first.
     * Flow:
     * 1. Create/switch domain in DeSec
     * 2. Create A records for each IP
     * 3. Wait for DNS propagation (90 seconds)
     * 4. Set PTR attribute on AWS Elastic IP
     *
     * @param propagationDelaySeconds DNS propagation delay in seconds (0 to skip)
     * @param useUniqueHostnames if true, each IP gets unique hostname; if false, all IPs share one hostname
     */
    private void executeDesecPtrWithNewDomain(List<IpAllocation> ipsForDns,
                                               List<IpAllocation> allSelectedIps,
                                               com.agency.mtacontrol.model.Credentials.DesecCredentials credentials,
                                               String newDomainName, String pattern,
                                               int propagationDelaySeconds, boolean useUniqueHostnames, Runnable onComplete) {
        // Show progress dialog
        Dialog<Void> progressDialog = new Dialog<>();
        progressDialog.setTitle("Setting PTR Records");
        progressDialog.setHeaderText("Creating domain and setting PTR records...");
        progressDialog.initOwner(contentArea.getScene().getWindow());
        progressDialog.setResizable(true);

        // Make dialog responsive
        progressDialog.getDialogPane().setMinWidth(550);
        progressDialog.getDialogPane().setMinHeight(450);
        progressDialog.getDialogPane().setPrefWidth(650);
        progressDialog.getDialogPane().setPrefHeight(550);
        progressDialog.getDialogPane().setMaxWidth(Double.MAX_VALUE);
        progressDialog.getDialogPane().setMaxHeight(Double.MAX_VALUE);

        VBox progressContent = new VBox(12);
        progressContent.setPadding(new Insets(16));
        progressContent.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(progressContent, Priority.ALWAYS);

        ProgressBar progressBar = new ProgressBar(0);
        progressBar.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(progressBar, Priority.ALWAYS);

        Label statusLabel = new Label("Initializing...");
        statusLabel.setWrapText(true);
        statusLabel.setMaxWidth(Double.MAX_VALUE);

        TextArea detailsArea = new TextArea();
        detailsArea.setEditable(false);
        detailsArea.setPrefHeight(300);
        detailsArea.setStyle("-fx-font-family: monospace; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
        detailsArea.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(detailsArea, Priority.ALWAYS);

        progressContent.getChildren().addAll(progressBar, statusLabel, detailsArea);
        progressDialog.getDialogPane().setContent(progressContent);

        ButtonType closeBtn = new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);
        progressDialog.getDialogPane().getButtonTypes().add(closeBtn);
        progressDialog.getDialogPane().lookupButton(closeBtn).setDisable(true);

        progressDialog.show();

        final int propagationDelay = propagationDelaySeconds;

        javafx.concurrent.Task<Void> task = new javafx.concurrent.Task<>() {
            @Override
            protected Void call() throws Exception {
                StringBuilder details = new StringBuilder();
                String apiToken = credentials.getApiToken();
                String fullDomain = newDomainName.endsWith(".dedyn.io") ? newDomainName : newDomainName + ".dedyn.io";
                String domainName = newDomainName.replace(".dedyn.io", "");

                com.agency.mtacontrol.service.dns.DesecAccountManager manager =
                        new com.agency.mtacontrol.service.dns.DesecAccountManager();

                // ========== PHASE 1: Create/Switch Domain ==========
                updateMessage("Phase 1/4: Creating domain...");
                appendDetail(details, "=== Phase 1: Domain Setup ===");
                appendDetail(details, "Creating domain: " + fullDomain);
                updateDetails(detailsArea, details.toString());

                com.agency.mtacontrol.service.dns.DesecAccountManager.DomainSwitchResult switchResult =
                        manager.switchDomain(apiToken, newDomainName);

                if (!switchResult.success) {
                    appendDetail(details, "ERROR: Failed to create domain: " + switchResult.error);
                    updateDetails(detailsArea, details.toString());
                    updateMessage("Failed to create domain");
                    return null;
                }

                appendDetail(details, "✓ Domain ready: " + fullDomain);
                if (switchResult.deletedDomains != null && !switchResult.deletedDomains.isEmpty()) {
                    appendDetail(details, "  (Deleted old domains: " + String.join(", ", switchResult.deletedDomains) + ")");
                }
                updateDetails(detailsArea, details.toString());

                // Update credentials with new domain
                credentials.setDomain(domainName);
                vaultService.saveCurrentVaultAsync();

                // ========== PHASE 2: Create A Records ==========
                appendDetail(details, "");
                int totalForDns = ipsForDns.size();
                int totalSelected = allSelectedIps.size();
                java.util.Map<IpAllocation, String> ipHostnameMap = new java.util.LinkedHashMap<>();
                int aRecordSuccess = 0;
                int aRecordFailed = 0;

                com.agency.mtacontrol.service.dns.DesecDnsService desecService =
                        new com.agency.mtacontrol.service.dns.DesecDnsService(credentials);

                if (useUniqueHostnames) {
                    // MODE: Unique hostname per IP
                    appendDetail(details, "=== Phase 2: Creating Individual A Records ===");
                    appendDetail(details, "Mode: Unique hostname per IP (recommended for AWS PTR)");
                    updateMessage("Phase 2/4: Adding IPs to DNS...");
                    updateDetails(detailsArea, details.toString());

                    for (int i = 0; i < totalForDns; i++) {
                        IpAllocation ip = ipsForDns.get(i);

                        // Generate UNIQUE hostname for THIS IP
                        String hostname = generateHostnameFromPattern(ip.getPublicIp(), pattern, fullDomain, i + 1);

                        // Extract subdomain for DeSec API
                        String subdomain = hostname.replace("." + fullDomain, "");
                        if (subdomain.equals(hostname)) {
                            subdomain = hostname.split("\\.")[0];
                        }

                        appendDetail(details, "Creating A record " + (i + 1) + "/" + totalForDns + ": " + hostname + " → " + ip.getPublicIp());
                        updateDetails(detailsArea, details.toString());

                        try {
                            desecService.setARecord(subdomain, ip.getPublicIp(), 3600);
                            ipHostnameMap.put(ip, hostname);
                            aRecordSuccess++;
                            appendDetail(details, "  ✓ Created successfully");
                        } catch (Exception e) {
                            appendDetail(details, "  ✗ Failed: " + e.getMessage());
                            aRecordFailed++;
                        }
                        updateDetails(detailsArea, details.toString());
                        updateProgress(i + 1, totalForDns * 3);
                        Thread.sleep(200);
                    }
                } else {
                    // MODE: Single hostname for all IPs
                    appendDetail(details, "=== Phase 2: Creating Single A Record (Multi-IP) ===");
                    appendDetail(details, "Mode: All IPs share one hostname");
                    updateMessage("Phase 2/4: Adding IPs to DNS...");
                    updateDetails(detailsArea, details.toString());

                    // Generate ONE hostname for all IPs
                    String hostname = generateHostnameFromPattern(ipsForDns.get(0).getPublicIp(), pattern, fullDomain, 1);
                    String subdomain = hostname.replace("." + fullDomain, "");
                    if (subdomain.equals(hostname)) {
                        subdomain = hostname.split("\\.")[0];
                    }

                    appendDetail(details, "Using hostname: " + hostname);
                    updateDetails(detailsArea, details.toString());

                    for (int i = 0; i < totalForDns; i++) {
                        IpAllocation ip = ipsForDns.get(i);
                        appendDetail(details, "Adding IP " + (i + 1) + "/" + totalForDns + ": " + ip.getPublicIp());
                        updateDetails(detailsArea, details.toString());

                        try {
                            desecService.quickAddARecord(subdomain, ip.getPublicIp(), 3600);
                            ipHostnameMap.put(ip, hostname);
                            aRecordSuccess++;
                            appendDetail(details, "  ✓ Added successfully");
                        } catch (Exception e) {
                            appendDetail(details, "  ✗ Failed: " + e.getMessage());
                            aRecordFailed++;
                        }
                        updateDetails(detailsArea, details.toString());
                        updateProgress(i + 1, totalForDns * 3);
                        Thread.sleep(100);
                    }
                }

                appendDetail(details, "");
                appendDetail(details, "A record creation complete: " + aRecordSuccess + " IPs processed, " + aRecordFailed + " failed");
                updateDetails(detailsArea, details.toString());

                // Validate minimum A records created
                if (aRecordSuccess < 1) {
                    appendDetail(details, "");
                    appendDetail(details, "ERROR: No A records could be created.");
                    appendDetail(details, "       Cannot proceed with PTR setup.");
                    updateDetails(detailsArea, details.toString());
                    updateMessage("Failed: No A records created");
                    return null;
                }

                appendDetail(details, "✓ " + aRecordSuccess + " IPs ready for PTR setup");
                updateDetails(detailsArea, details.toString());

                // ========== PHASE 3: Smart DNS Propagation Wait ==========
                appendDetail(details, "");
                appendDetail(details, "=== Phase 3: DNS Propagation ===");
                if (propagationDelay > 0) {
                    appendDetail(details, "Waiting for DNS records to propagate (smart polling, max " + propagationDelay + "s)...");
                    appendDetail(details, "(AWS requires A record to exist before setting PTR)");
                    updateDetails(detailsArea, details.toString());

                    // Initial wait before polling (30 seconds)
                    int initialWait = Math.min(30, propagationDelay);
                    appendDetail(details, "Initial wait: " + initialWait + " seconds...");
                    updateDetails(detailsArea, details.toString());

                    for (int remaining = initialWait; remaining > 0; remaining--) {
                        updateMessage("Phase 3/4: Initial DNS wait... " + remaining + "s remaining");
                        Thread.sleep(1000);
                    }

                    // Smart polling - check if DNS records are live
                    appendDetail(details, "Checking DNS propagation...");
                    updateDetails(detailsArea, details.toString());

                    int elapsed = initialWait;
                    int pollInterval = 5; // Check every 5 seconds
                    boolean allPropagated = false;

                    while (elapsed < propagationDelay && !allPropagated) {
                        try {
                            // Check a sample of records (first 3)
                            int checkedCount = 0;
                            int propagatedCount = 0;
                            int maxToCheck = Math.min(3, ipHostnameMap.size());

                            for (java.util.Map.Entry<IpAllocation, String> entry : ipHostnameMap.entrySet()) {
                                if (checkedCount >= maxToCheck) break;

                                String checkHostname = entry.getValue();
                                try {
                                    java.net.InetAddress[] addresses = java.net.InetAddress.getAllByName(checkHostname);
                                    if (addresses.length > 0) {
                                        propagatedCount++;
                                        appendDetail(details, "  ✓ " + checkHostname + " is live");
                                    }
                                } catch (java.net.UnknownHostException e) {
                                    appendDetail(details, "  ⏳ " + checkHostname + " not yet propagated");
                                }
                                updateDetails(detailsArea, details.toString());
                                checkedCount++;
                            }

                            if (propagatedCount >= Math.min(MIN_REQUIRED_A_RECORDS, maxToCheck)) {
                                appendDetail(details, "✓ DNS records confirmed live! (checked " + propagatedCount + "/" + checkedCount + ")");
                                updateDetails(detailsArea, details.toString());
                                allPropagated = true;
                                break;
                            }

                            appendDetail(details, "  " + propagatedCount + "/" + checkedCount + " records live, waiting " + pollInterval + "s...");
                            updateDetails(detailsArea, details.toString());

                        } catch (Exception e) {
                            appendDetail(details, "  Error checking DNS: " + e.getMessage());
                            updateDetails(detailsArea, details.toString());
                        }

                        // Wait before next poll
                        for (int i = 0; i < pollInterval && elapsed < propagationDelay; i++) {
                            updateMessage("Phase 3/4: DNS propagation polling... " + (propagationDelay - elapsed) + "s max remaining");
                            Thread.sleep(1000);
                            elapsed++;
                        }
                    }

                    if (allPropagated) {
                        appendDetail(details, "✓ DNS propagation confirmed early (saved " + (propagationDelay - elapsed) + " seconds!)");
                    } else {
                        appendDetail(details, "✓ DNS propagation wait complete (max time reached)");
                    }
                } else {
                    appendDetail(details, "Skipping DNS propagation wait (delay set to 0)");
                }
                updateDetails(detailsArea, details.toString());

                // ========== PHASE 4: Set PTR on AWS Elastic IPs (ALL Selected IPs) ==========
                appendDetail(details, "");
                appendDetail(details, "=== Phase 4: Setting PTR on AWS Elastic IPs ===");
                updateMessage("Phase 4/4: Setting PTR attributes on AWS...");
                updateDetails(detailsArea, details.toString());

                int ptrSuccess = 0;
                int ptrFailed = 0;
                int ptrSkipped = 0;
                int ptrIndex = 1;

                // Set PTR for IPs that have A records created (from ipHostnameMap)
                for (IpAllocation ip : allSelectedIps) {
                    // Get the unique hostname for this IP from the map
                    String ipHostname = ipHostnameMap.get(ip);
                    if (ipHostname == null) {
                        appendDetail(details, "Skipping " + ip.getPublicIp() + " - no A record created");
                        ptrSkipped++;
                        updateDetails(detailsArea, details.toString());
                        continue;
                    }

                    appendDetail(details, "Setting AWS PTR: " + ip.getPublicIp() + " -> " + ipHostname);
                    updateDetails(detailsArea, details.toString());

                    try {
                        com.agency.mtacontrol.service.cloud.AWSClientFactory factory =
                                createActiveClientFactory();
                        com.agency.mtacontrol.service.cloud.AWSNetworkService networkService =
                                new com.agency.mtacontrol.service.cloud.AWSNetworkService(factory);
                        networkService.setReverseDns(ip.getAllocationId(), ipHostname);
                        appendDetail(details, "  ✓ PTR set successfully");
                        ptrSuccess++;
                    } catch (Exception e) {
                        appendDetail(details, "  ✗ AWS Error: " + e.getMessage());
                        ptrFailed++;
                    }

                    updateProgress(totalSelected * 2 + ptrIndex, totalSelected * 3);
                    updateDetails(detailsArea, details.toString());
                    ptrIndex++;
                    Thread.sleep(300); // Slightly longer delay for AWS API
                }

                // ========== Complete ==========
                appendDetail(details, "");
                appendDetail(details, "========================================");
                appendDetail(details, "=== COMPLETE ===");
                appendDetail(details, "A Records created: " + aRecordSuccess + "/" + totalForDns);
                appendDetail(details, "PTR attributes set: " + ptrSuccess + "/" + totalSelected);
                if (ptrFailed > 0) {
                    appendDetail(details, "Failed: " + ptrFailed);
                }
                updateDetails(detailsArea, details.toString());
                updateMessage("Complete: " + ptrSuccess + " PTR records set, " + ptrFailed + " failed");

                return null;
            }

            private void appendDetail(StringBuilder sb, String line) {
                sb.append(java.time.LocalTime.now().toString().substring(0, 8))
                        .append(" ").append(line).append("\n");
            }

            private void updateDetails(TextArea area, String text) {
                Platform.runLater(() -> {
                    area.setText(text);
                    area.setScrollTop(Double.MAX_VALUE);
                });
            }
        };

        progressBar.progressProperty().bind(task.progressProperty());
        statusLabel.textProperty().bind(task.messageProperty());

        task.setOnSucceeded(e -> {
            progressDialog.getDialogPane().lookupButton(closeBtn).setDisable(false);
            if (onComplete != null) onComplete.run();
        });

        task.setOnFailed(e -> {
            progressDialog.getDialogPane().lookupButton(closeBtn).setDisable(false);
            Throwable ex = task.getException();
            if (ex != null) {
                Platform.runLater(() -> {
                    statusLabel.textProperty().unbind();
                    statusLabel.setText("Error: " + ex.getMessage());
                });
            }
        });

        backgroundExecutor.submit(task);
    }

    /**
     * Generate hostname from pattern for an IP.
     */
    private String generateHostnameFromPattern(String publicIp, String pattern, String domain, int index) {
        String hostname = pattern;
        hostname = hostname.replace("{ip}", publicIp.replace(".", "-"));

        String[] octets = publicIp.split("\\.");
        if (octets.length == 4) {
            hostname = hostname.replace("{ip_last}", octets[3]);
        }
        hostname = hostname.replace("{index}", String.valueOf(index));

        if (!hostname.contains(".")) {
            hostname = hostname + "." + domain;
        }

        return hostname;
    }

    /**
     * Execute PTR creation for multiple IPs using existing domain.
     * Flow:
     * 1. Create A records for each IP in DNS
     * 2. Wait for DNS propagation (90 seconds)
     * 3. Set PTR attribute on AWS Elastic IP
     *
     * @param useUniqueHostnames if true, each IP gets unique hostname; if false, all IPs share one hostname
     */
    private void executePtrCreation(List<IpAllocation> ipsForDns,
                                     List<IpAllocation> allSelectedIps,
                                     com.agency.mtacontrol.model.Credentials.DesecCredentials credentials,
                                     String desecDomain, String pattern,
                                     String fullDomain, int propagationDelaySeconds, boolean useUniqueHostnames, Runnable onComplete) {
        // Show progress dialog
        Dialog<Void> progressDialog = new Dialog<>();
        progressDialog.setTitle("Setting PTR Records");
        progressDialog.setHeaderText("Creating PTR records...");
        progressDialog.initOwner(contentArea.getScene().getWindow());
        progressDialog.setResizable(true);

        // Make dialog responsive
        progressDialog.getDialogPane().setMinWidth(550);
        progressDialog.getDialogPane().setMinHeight(450);
        progressDialog.getDialogPane().setPrefWidth(650);
        progressDialog.getDialogPane().setPrefHeight(550);
        progressDialog.getDialogPane().setMaxWidth(Double.MAX_VALUE);
        progressDialog.getDialogPane().setMaxHeight(Double.MAX_VALUE);

        VBox progressContent = new VBox(12);
        progressContent.setPadding(new Insets(16));
        progressContent.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(progressContent, Priority.ALWAYS);

        ProgressBar progressBar = new ProgressBar(0);
        progressBar.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(progressBar, Priority.ALWAYS);

        Label statusLabel = new Label("Initializing...");
        statusLabel.setWrapText(true);
        statusLabel.setMaxWidth(Double.MAX_VALUE);

        TextArea detailsArea = new TextArea();
        detailsArea.setEditable(false);
        detailsArea.setPrefHeight(300);
        detailsArea.setStyle("-fx-font-family: monospace; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
        detailsArea.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(detailsArea, Priority.ALWAYS);

        progressContent.getChildren().addAll(progressBar, statusLabel, detailsArea);
        progressDialog.getDialogPane().setContent(progressContent);

        ButtonType closeBtn = new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);
        progressDialog.getDialogPane().getButtonTypes().add(closeBtn);
        progressDialog.getDialogPane().lookupButton(closeBtn).setDisable(true);

        progressDialog.show();

        final int propagationDelay = propagationDelaySeconds;

        // Execute in background
        javafx.concurrent.Task<Void> task = new javafx.concurrent.Task<>() {
            @Override
            protected Void call() throws Exception {
                com.agency.mtacontrol.service.dns.PtrRecordService ptrService =
                        new com.agency.mtacontrol.service.dns.PtrRecordService(vaultService.getCurrentVault());

                int totalForDns = ipsForDns.size();
                int totalSelected = allSelectedIps.size();
                StringBuilder details = new StringBuilder();

                // ========== PHASE 1: Test Connection ==========
                updateMessage("Phase 1/3: Testing connection...");
                appendDetail(details, "=== Phase 1: Connection Test ===");
                appendDetail(details, "Testing connection to DeSec for domain: " + fullDomain);
                updateDetails(detailsArea, details.toString());

                // Test connection using the DeSec service directly with credentials
                try {
                    com.agency.mtacontrol.service.dns.DesecDnsService desecService =
                            new com.agency.mtacontrol.service.dns.DesecDnsService(credentials);
                    if (!desecService.testConnection()) {
                        appendDetail(details, "ERROR: Failed to connect to DeSec. Check credentials.");
                        updateDetails(detailsArea, details.toString());
                        return null;
                    }
                    appendDetail(details, "✓ Connection successful!");
                    updateDetails(detailsArea, details.toString());
                } catch (Exception e) {
                    appendDetail(details, "ERROR: Connection failed: " + e.getMessage());
                    updateDetails(detailsArea, details.toString());
                    return null;
                }

                // ========== PHASE 2: Create A Records ==========
                appendDetail(details, "");
                java.util.Map<IpAllocation, String> ipHostnameMap = new java.util.LinkedHashMap<>();
                int aRecordSuccess = 0;
                int aRecordFailed = 0;

                com.agency.mtacontrol.service.dns.DesecDnsService desecService =
                        new com.agency.mtacontrol.service.dns.DesecDnsService(credentials);

                if (useUniqueHostnames) {
                    // MODE: Unique hostname per IP
                    appendDetail(details, "=== Phase 1: Creating Individual A Records ===");
                    appendDetail(details, "Mode: Unique hostname per IP (recommended for AWS PTR)");
                    updateMessage("Phase 1/3: Adding IPs to DNS...");
                    updateDetails(detailsArea, details.toString());

                    for (int i = 0; i < totalForDns; i++) {
                        IpAllocation ip = ipsForDns.get(i);

                        // Generate UNIQUE hostname for THIS IP
                        String hostname = generateHostnameFromPattern(ip.getPublicIp(), pattern, fullDomain, i + 1);

                        // Extract subdomain for DeSec API
                        String subdomain = hostname.replace("." + fullDomain, "");
                        if (subdomain.equals(hostname)) {
                            subdomain = hostname.split("\\.")[0];
                        }

                        appendDetail(details, "Creating A record " + (i + 1) + "/" + totalForDns + ": " + hostname + " → " + ip.getPublicIp());
                        updateDetails(detailsArea, details.toString());

                        try {
                            desecService.setARecord(subdomain, ip.getPublicIp(), 3600);
                            ipHostnameMap.put(ip, hostname);
                            aRecordSuccess++;
                            appendDetail(details, "  ✓ Created successfully");
                        } catch (Exception e) {
                            appendDetail(details, "  ✗ Failed: " + e.getMessage());
                            aRecordFailed++;
                        }
                        updateDetails(detailsArea, details.toString());
                        updateProgress(i + 1, totalForDns * 3);
                        Thread.sleep(200);
                    }
                } else {
                    // MODE: Single hostname for all IPs
                    appendDetail(details, "=== Phase 1: Creating Single A Record (Multi-IP) ===");
                    appendDetail(details, "Mode: All IPs share one hostname");
                    updateMessage("Phase 1/3: Adding IPs to DNS...");
                    updateDetails(detailsArea, details.toString());

                    // Generate ONE hostname for all IPs
                    String hostname = generateHostnameFromPattern(ipsForDns.get(0).getPublicIp(), pattern, fullDomain, 1);
                    String subdomain = hostname.replace("." + fullDomain, "");
                    if (subdomain.equals(hostname)) {
                        subdomain = hostname.split("\\.")[0];
                    }

                    appendDetail(details, "Using hostname: " + hostname);
                    updateDetails(detailsArea, details.toString());

                    for (int i = 0; i < totalForDns; i++) {
                        IpAllocation ip = ipsForDns.get(i);
                        appendDetail(details, "Adding IP " + (i + 1) + "/" + totalForDns + ": " + ip.getPublicIp());
                        updateDetails(detailsArea, details.toString());

                        try {
                            desecService.quickAddARecord(subdomain, ip.getPublicIp(), 3600);
                            ipHostnameMap.put(ip, hostname);
                            aRecordSuccess++;
                            appendDetail(details, "  ✓ Added successfully");
                        } catch (Exception e) {
                            appendDetail(details, "  ✗ Failed: " + e.getMessage());
                            aRecordFailed++;
                        }
                        updateDetails(detailsArea, details.toString());
                        updateProgress(i + 1, totalForDns * 3);
                        Thread.sleep(100);
                    }
                }

                appendDetail(details, "");
                appendDetail(details, "A record creation complete: " + aRecordSuccess + " IPs processed, " + aRecordFailed + " failed");
                updateDetails(detailsArea, details.toString());

                // Validate minimum A records created
                if (aRecordSuccess < 1) {
                    appendDetail(details, "");
                    appendDetail(details, "ERROR: No A records could be created.");
                    appendDetail(details, "       Cannot proceed with PTR setup.");
                    updateDetails(detailsArea, details.toString());
                    updateMessage("Failed: No A records created");
                    return null;
                }

                appendDetail(details, "✓ " + aRecordSuccess + " IPs ready for PTR setup");
                updateDetails(detailsArea, details.toString());

                // ========== PHASE 3: Smart DNS Propagation Wait ==========
                appendDetail(details, "");
                appendDetail(details, "=== Phase 2: DNS Propagation ===");
                if (propagationDelay > 0) {
                    appendDetail(details, "Waiting for DNS records to propagate (smart polling, max " + propagationDelay + "s)...");
                    appendDetail(details, "(AWS requires A record to exist before setting PTR)");
                    updateDetails(detailsArea, details.toString());

                    // Initial wait before polling (30 seconds)
                    int initialWait = Math.min(30, propagationDelay);
                    appendDetail(details, "Initial wait: " + initialWait + " seconds...");
                    updateDetails(detailsArea, details.toString());

                    for (int remaining = initialWait; remaining > 0; remaining--) {
                        updateMessage("Phase 2/3: Initial DNS wait... " + remaining + "s remaining");
                        Thread.sleep(1000);
                    }

                    // Smart polling - check if DNS records are live
                    appendDetail(details, "Checking DNS propagation...");
                    updateDetails(detailsArea, details.toString());

                    int elapsed = initialWait;
                    int pollInterval = 5; // Check every 5 seconds
                    boolean allPropagated = false;

                    while (elapsed < propagationDelay && !allPropagated) {
                        try {
                            // Check a sample of records (first 3)
                            int checkedCount = 0;
                            int propagatedCount = 0;
                            int maxToCheck = Math.min(3, ipHostnameMap.size());

                            for (java.util.Map.Entry<IpAllocation, String> entry : ipHostnameMap.entrySet()) {
                                if (checkedCount >= maxToCheck) break;

                                String checkHostname = entry.getValue();
                                try {
                                    java.net.InetAddress[] addresses = java.net.InetAddress.getAllByName(checkHostname);
                                    if (addresses.length > 0) {
                                        propagatedCount++;
                                        appendDetail(details, "  ✓ " + checkHostname + " is live");
                                    }
                                } catch (java.net.UnknownHostException e) {
                                    appendDetail(details, "  ⏳ " + checkHostname + " not yet propagated");
                                }
                                updateDetails(detailsArea, details.toString());
                                checkedCount++;
                            }

                            if (propagatedCount >= Math.min(MIN_REQUIRED_A_RECORDS, maxToCheck)) {
                                appendDetail(details, "✓ DNS records confirmed live! (checked " + propagatedCount + "/" + checkedCount + ")");
                                updateDetails(detailsArea, details.toString());
                                allPropagated = true;
                                break;
                            }

                            appendDetail(details, "  " + propagatedCount + "/" + checkedCount + " records live, waiting " + pollInterval + "s...");
                            updateDetails(detailsArea, details.toString());

                        } catch (Exception e) {
                            appendDetail(details, "  Error checking DNS: " + e.getMessage());
                            updateDetails(detailsArea, details.toString());
                        }

                        // Wait before next poll
                        for (int i = 0; i < pollInterval && elapsed < propagationDelay; i++) {
                            updateMessage("Phase 2/3: DNS propagation polling... " + (propagationDelay - elapsed) + "s max remaining");
                            Thread.sleep(1000);
                            elapsed++;
                        }
                    }

                    if (allPropagated) {
                        appendDetail(details, "✓ DNS propagation confirmed early (saved " + (propagationDelay - elapsed) + " seconds!)");
                    } else {
                        appendDetail(details, "✓ DNS propagation wait complete (max time reached)");
                    }
                } else {
                    appendDetail(details, "Skipping DNS propagation wait (delay set to 0)");
                }
                updateDetails(detailsArea, details.toString());

                // ========== PHASE 3: Set PTR on AWS Elastic IPs ==========
                appendDetail(details, "");
                appendDetail(details, "=== Phase 3: Setting PTR on AWS Elastic IPs ===");
                updateMessage("Phase 3/3: Setting PTR attributes on AWS...");
                updateDetails(detailsArea, details.toString());

                int ptrSuccess = 0;
                int ptrFailed = 0;
                int ptrSkipped = 0;
                int ptrIndex = 1;

                // Set PTR for IPs that have A records created (from ipHostnameMap)
                for (IpAllocation ip : allSelectedIps) {
                    // Get the unique hostname for this IP from the map
                    String ipHostname = ipHostnameMap.get(ip);
                    if (ipHostname == null) {
                        appendDetail(details, "Skipping " + ip.getPublicIp() + " - no A record created");
                        ptrSkipped++;
                        updateDetails(detailsArea, details.toString());
                        continue;
                    }

                    appendDetail(details, "Setting AWS PTR: " + ip.getPublicIp() + " -> " + ipHostname);
                    updateDetails(detailsArea, details.toString());

                    try {
                        com.agency.mtacontrol.service.cloud.AWSClientFactory factory =
                                createActiveClientFactory();
                        com.agency.mtacontrol.service.cloud.AWSNetworkService networkService =
                                new com.agency.mtacontrol.service.cloud.AWSNetworkService(factory);
                        networkService.setReverseDns(ip.getAllocationId(), ipHostname);
                        appendDetail(details, "  ✓ PTR set successfully");
                        ptrSuccess++;
                    } catch (Exception e) {
                        appendDetail(details, "  ✗ AWS Error: " + e.getMessage());
                        ptrFailed++;
                    }

                    updateProgress(totalSelected * 2 + ptrIndex, totalSelected * 3);
                    updateDetails(detailsArea, details.toString());
                    ptrIndex++;
                    Thread.sleep(300); // Slightly longer delay for AWS API
                }

                // ========== Complete ==========
                appendDetail(details, "");
                appendDetail(details, "========================================");
                appendDetail(details, "=== COMPLETE ===");
                appendDetail(details, "A Records created: " + aRecordSuccess + "/" + totalForDns);
                appendDetail(details, "PTR attributes set: " + ptrSuccess + "/" + totalSelected);
                if (ptrFailed > 0) {
                    appendDetail(details, "Failed: " + ptrFailed);
                }
                updateDetails(detailsArea, details.toString());
                updateMessage("Complete: " + ptrSuccess + " PTR records set, " + ptrFailed + " failed");

                return null;
            }

            private void appendDetail(StringBuilder sb, String line) {
                sb.append(java.time.LocalTime.now().toString().substring(0, 8))
                        .append(" ").append(line).append("\n");
            }

            private void updateDetails(TextArea area, String text) {
                Platform.runLater(() -> {
                    area.setText(text);
                    area.setScrollTop(Double.MAX_VALUE);
                });
            }
        };

        progressBar.progressProperty().bind(task.progressProperty());
        statusLabel.textProperty().bind(task.messageProperty());

        task.setOnSucceeded(e -> {
            progressDialog.getDialogPane().lookupButton(closeBtn).setDisable(false);
            if (onComplete != null) {
                onComplete.run();
            }
        });

        task.setOnFailed(e -> {
            progressDialog.getDialogPane().lookupButton(closeBtn).setDisable(false);
            Throwable ex = task.getException();
            if (ex != null) {
                Platform.runLater(() -> {
                    statusLabel.textProperty().unbind();
                    statusLabel.setText("Error: " + ex.getMessage());
                });
            }
        });

        backgroundExecutor.submit(task);
    }

    /**
     * Helper class for PTR preview table.
     */
    private static class PtrPreviewRow {
        final String ip;
        final String hostname;

        PtrPreviewRow(String ip, String hostname) {
            this.ip = ip;
            this.hostname = hostname;
        }
    }

    private Pane buildDnsView() {
        VBox view = new VBox(16);

        Label title = new Label("DNS Management");
        title.getStyleClass().add("page-title");

        // Tabs for different providers
        TabPane tabPane = new TabPane();

        // DNS Tools tab (first for visibility)
        Tab dnsToolsTab = new Tab("DNS Tools");
        dnsToolsTab.setClosable(false);
        dnsToolsTab.setContent(buildDnsToolsPane());

        Tab cloudflareTab = new Tab("Cloudflare");
        cloudflareTab.setClosable(false);
        cloudflareTab.setContent(buildCloudflareAccountPane());

        Tab desecTab = new Tab("DeSec");
        desecTab.setClosable(false);
        desecTab.setContent(buildDesecAccountPane());

        Tab namecheapTab = new Tab("Namecheap");
        namecheapTab.setClosable(false);
        namecheapTab.setContent(buildNamecheapAccountPane());

        Tab godaddyTab = new Tab("GoDaddy");
        godaddyTab.setClosable(false);
        godaddyTab.setContent(buildGodaddyAccountPane());

        tabPane.getTabs().addAll(dnsToolsTab, cloudflareTab, desecTab, namecheapTab, godaddyTab);

        VBox.setVgrow(tabPane, Priority.ALWAYS);

        view.getChildren().addAll(title, tabPane);
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(60, title, tabPane).play();

        return view;
    }

    /**
     * Build DNS Tools pane with health dashboard and quick access tools.
     */
    private Pane buildDnsToolsPane() {
        VBox pane = new VBox(16);
        pane.setPadding(new Insets(16));
        pane.getStyleClass().add("bg-primary");

        // Quick Actions Section
        Label quickActionsLabel = new Label("Quick Actions");
        quickActionsLabel.getStyleClass().add("label-section-header");

        HBox quickActions = new HBox(12);
        quickActions.setAlignment(Pos.CENTER_LEFT);

        // Email Auth Analyzer button
        Button emailAuthBtn = new Button("Email Auth Analyzer");
        FontIcon emailIcon = new FontIcon(FontAwesomeSolid.ENVELOPE_OPEN_TEXT);
        emailIcon.setIconSize(14);
        emailIcon.setIconColor(Color.WHITE);
        emailAuthBtn.setGraphic(emailIcon);
        emailAuthBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 10 16; -fx-font-weight: bold; -fx-cursor: hand;");
        emailAuthBtn.setOnAction(e -> {
            EmailAuthAnalyzerDialog dialog = new EmailAuthAnalyzerDialog();
            dialog.initOwner(contentArea.getScene().getWindow());
            dialog.show();
        });

        // DNS Propagation Checker button
        Button propagationBtn = new Button("Propagation Checker");
        FontIcon propIcon = new FontIcon(FontAwesomeSolid.GLOBE);
        propIcon.setIconSize(14);
        propIcon.setIconColor(Color.WHITE);
        propagationBtn.setGraphic(propIcon);
        propagationBtn.setStyle("-fx-background-color: " + AppTheme.SUCCESS_DARK + "; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 10 16; -fx-font-weight: bold; -fx-cursor: hand;");
        propagationBtn.setOnAction(e -> {
            DnsPropagationDialog dialog = new DnsPropagationDialog();
            dialog.initOwner(contentArea.getScene().getWindow());
            dialog.showDialog();
        });

        // Blacklist Checker button
        Button blacklistBtn = new Button("Blacklist Checker");
        FontIcon blacklistIcon = new FontIcon(FontAwesomeSolid.BAN);
        blacklistIcon.setIconSize(14);
        blacklistIcon.setIconColor(Color.WHITE);
        blacklistBtn.setGraphic(blacklistIcon);
        blacklistBtn.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 10 16; -fx-font-weight: bold; -fx-cursor: hand;");
        blacklistBtn.setOnAction(e -> showBlacklistCheckerDialog());

        // DNS Lookup button
        Button lookupBtn = new Button("DNS Lookup");
        FontIcon lookupIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        lookupIcon.setIconSize(14);
        lookupIcon.setIconColor(Color.web("#1f2328"));
        lookupBtn.setGraphic(lookupIcon);
        lookupBtn.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-text-fill: " + AppTheme.textPrimary() + "; " +
                "-fx-background-radius: 6; -fx-padding: 10 16; -fx-font-weight: bold; -fx-cursor: hand; " +
                "-fx-border-color: " + AppTheme.BORDER_MEDIUM + "; -fx-border-radius: 6;");
        lookupBtn.setOnAction(e -> showDnsLookupDialog());

        quickActions.getChildren().addAll(emailAuthBtn, propagationBtn, blacklistBtn, lookupBtn);

        // DNS Health Dashboard
        Label dashboardLabel = new Label("Domain Health Dashboard");
        dashboardLabel.getStyleClass().add("label-section-header");

        DnsHealthDashboard healthDashboard = new DnsHealthDashboard(new DnsAuditService());
        VBox.setVgrow(healthDashboard, Priority.ALWAYS);

        pane.getChildren().addAll(quickActionsLabel, quickActions, dashboardLabel, healthDashboard);

        return pane;
    }

    /**
     * Show DNS Blacklist Checker dialog.
     */
    private void showBlacklistCheckerDialog() {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("DNS Blacklist Checker");
        dialog.setHeaderText("Check if an IP or domain is blacklisted");
        dialog.initOwner(contentArea.getScene().getWindow());
        dialog.setResizable(true);
        dialog.getDialogPane().setPrefWidth(600);
        dialog.getDialogPane().setPrefHeight(500);

        VBox content = new VBox(16);
        content.setPadding(new Insets(16));
        content.getStyleClass().add("bg-primary");

        // Input section
        HBox inputRow = new HBox(12);
        inputRow.setAlignment(Pos.CENTER_LEFT);

        TextField queryField = new TextField();
        queryField.setPromptText("Enter IP address or domain (e.g., 1.2.3.4 or example.com)");
        queryField.setPrefWidth(350);
        queryField.setStyle("-fx-background-radius: 6; -fx-border-radius: 6; -fx-padding: 8 12;");
        HBox.setHgrow(queryField, Priority.ALWAYS);

        Button checkBtn = new Button("Check");
        FontIcon checkIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        checkIcon.setIconSize(14);
        checkIcon.setIconColor(Color.WHITE);
        checkBtn.setGraphic(checkIcon);
        checkBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 8 16; -fx-font-weight: bold;");

        inputRow.getChildren().addAll(queryField, checkBtn);

        // Results area
        VBox resultsBox = new VBox(8);
        resultsBox.setPadding(new Insets(12));
        resultsBox.getStyleClass().add("card");

        Label statusLabel = new Label("Enter an IP or domain and click Check");
        statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-text-fill: " + AppTheme.NEUTRAL + ";");

        TableView<BlacklistResultRow> resultsTable = new TableView<>();
        resultsTable.setPlaceholder(EmptyState.noSearchResults().compact());
        resultsTable.setPrefHeight(300);

        TableColumn<BlacklistResultRow, String> blCol = new TableColumn<>("Blacklist");
        blCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().blacklist));
        blCol.setPrefWidth(200);

        TableColumn<BlacklistResultRow, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().status));
        statusCol.setPrefWidth(100);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    setText(item);
                    if ("Listed".equals(item)) {
                        getStyleClass().add("danger-text-bold");
                    } else if ("Clean".equals(item)) {
                        setStyle("-fx-text-fill: " + AppTheme.SUCCESS_DARK + "; -fx-font-weight: bold;");
                    } else {
                        setStyle("-fx-text-fill: " + AppTheme.NEUTRAL + ";");
                    }
                }
            }
        });

        TableColumn<BlacklistResultRow, String> severityCol = new TableColumn<>("Severity");
        severityCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().severity));
        severityCol.setPrefWidth(100);

        TableColumn<BlacklistResultRow, String> responseCol = new TableColumn<>("Response");
        responseCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().response));
        responseCol.setPrefWidth(150);

        resultsTable.getColumns().addAll(blCol, statusCol, severityCol, responseCol);
        resultsTable.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        resultsBox.getChildren().addAll(statusLabel, resultsTable);
        VBox.setVgrow(resultsBox, Priority.ALWAYS);

        // Check action
        DnsBlacklistService blacklistService = new DnsBlacklistService();
        checkBtn.setOnAction(e -> {
            String query = queryField.getText().trim();
            if (query.isEmpty()) {
                statusLabel.setText("Please enter an IP or domain");
                statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-text-fill: " + AppTheme.DANGER + ";");
                return;
            }

            statusLabel.setText("Checking blacklists...");
            statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-text-fill: #0969DA;");
            resultsTable.getItems().clear();
            checkBtn.setDisable(true);

            backgroundExecutor.submit(() -> {
                try {
                    DnsBlacklistService.BlacklistReport report;
                    if (query.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) {
                        report = blacklistService.checkIP(query);
                    } else {
                        report = blacklistService.checkDomain(query);
                    }

                    Platform.runLater(() -> {
                        if (!report.isClean()) {
                            statusLabel.setText(String.format("⚠ Listed on %d blacklist(s) - Risk: %s",
                                    report.getListedCount(), report.getStatus()));
                            statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.DANGER + ";");
                        } else {
                            statusLabel.setText("✓ Not listed on any blacklists");
                            statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.SUCCESS_DARK + ";");
                        }

                        for (DnsBlacklistService.BlacklistCheckResult result : report.getResults()) {
                            BlacklistResultRow row = new BlacklistResultRow();
                            row.blacklist = result.getInfo() != null ? result.getInfo().getName() : result.getBlacklist();
                            row.status = result.isListed() ? "Listed" : "Clean";
                            row.severity = result.getInfo() != null ? result.getInfo().getSeverity().name() : "-";
                            row.response = result.getReturnCode() != null ? result.getReturnCode() : "-";
                            resultsTable.getItems().add(row);
                        }
                        checkBtn.setDisable(false);
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        statusLabel.setText("Error: " + ex.getMessage());
                        statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-text-fill: " + AppTheme.DANGER + ";");
                        checkBtn.setDisable(false);
                    });
                }
            });
        });

        content.getChildren().addAll(inputRow, resultsBox);

        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.showAndWait();

        blacklistService.shutdown();
    }

    /**
     * Show DNS Lookup dialog.
     */
    private void showDnsLookupDialog() {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("DNS Lookup");
        dialog.setHeaderText("Lookup DNS records for a hostname");
        dialog.initOwner(contentArea.getScene().getWindow());
        dialog.setResizable(true);
        dialog.getDialogPane().setPrefWidth(600);
        dialog.getDialogPane().setPrefHeight(450);

        VBox content = new VBox(16);
        content.setPadding(new Insets(16));
        content.getStyleClass().add("bg-primary");

        // Input section
        HBox inputRow = new HBox(12);
        inputRow.setAlignment(Pos.CENTER_LEFT);

        TextField hostnameField = new TextField();
        hostnameField.setPromptText("Enter hostname (e.g., example.com)");
        hostnameField.setPrefWidth(300);
        hostnameField.setStyle("-fx-background-radius: 6; -fx-border-radius: 6; -fx-padding: 8 12;");
        HBox.setHgrow(hostnameField, Priority.ALWAYS);

        ComboBox<DnsVerificationService.RecordType> typeCombo = new ComboBox<>();
        typeCombo.getItems().addAll(DnsVerificationService.RecordType.values());
        typeCombo.setValue(DnsVerificationService.RecordType.A);
        typeCombo.setStyle("-fx-background-radius: 6;");

        Button lookupBtn = new Button("Lookup");
        FontIcon lookupIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        lookupIcon.setIconSize(14);
        lookupIcon.setIconColor(Color.WHITE);
        lookupBtn.setGraphic(lookupIcon);
        lookupBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 8 16; -fx-font-weight: bold;");

        inputRow.getChildren().addAll(hostnameField, typeCombo, lookupBtn);

        // Results area
        VBox resultsBox = new VBox(8);
        resultsBox.setPadding(new Insets(12));
        resultsBox.getStyleClass().add("card");

        Label statusLabel = new Label("Enter a hostname and select record type");
        statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-text-fill: " + AppTheme.NEUTRAL + ";");

        TextArea resultsArea = new TextArea();
        resultsArea.setEditable(false);
        resultsArea.setWrapText(true);
        resultsArea.setPrefHeight(250);
        resultsArea.setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");

        resultsBox.getChildren().addAll(statusLabel, resultsArea);
        VBox.setVgrow(resultsBox, Priority.ALWAYS);

        // Lookup action
        DnsVerificationService dnsService = new DnsVerificationService();
        lookupBtn.setOnAction(e -> {
            String hostname = hostnameField.getText().trim();
            if (hostname.isEmpty()) {
                statusLabel.setText("Please enter a hostname");
                statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-text-fill: " + AppTheme.DANGER + ";");
                return;
            }

            statusLabel.setText("Looking up...");
            statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-text-fill: #0969DA;");
            resultsArea.clear();
            lookupBtn.setDisable(true);

            backgroundExecutor.submit(() -> {
                try {
                    DnsVerificationService.RecordType recordType = typeCombo.getValue();
                    DnsVerificationService.DnsLookupResult result = dnsService.lookup(
                            hostname, recordType, "System DNS", null);

                    Platform.runLater(() -> {
                        if (result.isSuccess()) {
                            statusLabel.setText(String.format("✓ Found %d record(s) in %dms",
                                    result.getRecords().size(), result.getResponseTimeMs()));
                            statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.SUCCESS_DARK + ";");

                            StringBuilder sb = new StringBuilder();
                            sb.append("Hostname: ").append(hostname).append("\n");
                            sb.append("Record Type: ").append(recordType).append("\n");
                            sb.append("Response Time: ").append(result.getResponseTimeMs()).append("ms\n");
                            sb.append("\nRecords:\n");
                            sb.append("─".repeat(50)).append("\n");
                            for (String record : result.getRecords()) {
                                sb.append(record).append("\n");
                            }
                            resultsArea.setText(sb.toString());
                        } else {
                            statusLabel.setText("No records found or lookup failed");
                            statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-text-fill: " + AppTheme.WARNING_DARK + ";");
                            resultsArea.setText("Error: " + (result.getError() != null ? result.getError() : "No records found"));
                        }
                        lookupBtn.setDisable(false);
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        statusLabel.setText("Error: " + ex.getMessage());
                        statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-text-fill: " + AppTheme.DANGER + ";");
                        lookupBtn.setDisable(false);
                    });
                }
            });
        });

        content.getChildren().addAll(inputRow, resultsBox);

        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.showAndWait();

        dnsService.shutdown();
    }

    /**
     * Helper class for blacklist result table rows.
     */
    private static class BlacklistResultRow {
        String blacklist;
        String status;
        String severity;
        String response;
    }

    // ==================== Cloudflare Account Management ====================

    /**
     * Build Cloudflare account management pane.
     */
    private Pane buildCloudflareAccountPane() {
        VBox pane = new VBox(16);
        pane.setPadding(new Insets(16));

        Label desc = new Label("Manage Cloudflare accounts for DNS management. Add your API tokens to manage zones.");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(desc, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        desc.setWrapText(true);

        // Account status card
        VBox statusCard = new VBox(0);
        statusCard.getStyleClass().add("card-status");

        HBox statusHeader = new HBox();
        statusHeader.setPadding(new Insets(12));
        statusHeader.getStyleClass().add("section-status-header");
        Label statusTitle = new Label("Account Status");
        statusTitle.getStyleClass().add("label-section-header");
        statusHeader.getChildren().add(statusTitle);

        VBox statusContent = new VBox(8);
        statusContent.setPadding(new Insets(12));
        Label statusLabel = new Label("No Cloudflare account configured");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        statusContent.getChildren().add(statusLabel);
        statusCard.getChildren().addAll(statusHeader, statusContent);

        // Action buttons
        HBox actionBar = new HBox(12);
        actionBar.setAlignment(Pos.CENTER_LEFT);

        Button addAccountBtn = new Button("Add Cloudflare Account");
        addAccountBtn.getStyleClass().addAll("button", "button-primary");
        FontIcon addIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addIcon.setIconSize(12);
        addIcon.setIconColor(Color.WHITE);
        addAccountBtn.setGraphic(addIcon);

        Button refreshStatusBtn = new Button("Refresh Status");
        refreshStatusBtn.getStyleClass().add("button");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(12);
        refreshStatusBtn.setGraphic(refreshIcon);

        Button editAccountBtn = new Button("Edit Account");
        editAccountBtn.getStyleClass().add("button");
        editAccountBtn.setDisable(true);
        FontIcon editIcon = new FontIcon(FontAwesomeSolid.PEN);
        editIcon.setIconSize(12);
        editAccountBtn.setGraphic(editIcon);

        Button removeAccountBtn = new Button("Remove Account");
        removeAccountBtn.getStyleClass().add("button");
        removeAccountBtn.getStyleClass().add("button-danger-text");
        removeAccountBtn.setDisable(true);

        actionBar.getChildren().addAll(addAccountBtn, refreshStatusBtn, editAccountBtn, removeAccountBtn);

        // Accounts table
        TableView<DnsAccountRow> accountsTable = new TableView<>();
        accountsTable.setPlaceholder(EmptyState.emptyTable("Cloudflare accounts").compact());
        accountsTable.setPrefHeight(200);
        accountsTable.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);

        TableColumn<DnsAccountRow, String> nameCol = new TableColumn<>("Account Name");
        nameCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().name));
        nameCol.setPrefWidth(180);

        TableColumn<DnsAccountRow, String> zoneCol = new TableColumn<>("Zone");
        zoneCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().zone));
        zoneCol.setPrefWidth(250);

        TableColumn<DnsAccountRow, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().status));
        statusCol.setPrefWidth(100);
        statusCol.setCellFactory(col -> createStatusCell());

        accountsTable.getColumns().addAll(nameCol, zoneCol, statusCol);
        accountsTable.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        // Enable/disable buttons based on selection
        accountsTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            boolean hasSelection = newVal != null;
            editAccountBtn.setDisable(!hasSelection);
            removeAccountBtn.setDisable(!hasSelection);
        });

        // Load accounts
        Runnable refreshAccounts = () -> {
            accountsTable.getItems().clear();
            com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
            if (vault != null && vault.getVisibleCredentials() != null) {
                for (com.agency.mtacontrol.model.Credentials cred : vault.getVisibleCredentials()) {
                    if (cred instanceof com.agency.mtacontrol.model.Credentials.CloudflareCredentials) {
                        com.agency.mtacontrol.model.Credentials.CloudflareCredentials cfCred =
                                (com.agency.mtacontrol.model.Credentials.CloudflareCredentials) cred;
                        DnsAccountRow row = new DnsAccountRow();
                        row.name = cfCred.getLabel() != null ? cfCred.getLabel() : "Cloudflare Account";
                        row.zone = cfCred.getZoneName() != null ? cfCred.getZoneName() : "(not configured)";
                        row.status = "Configured";
                        row.credentials = cfCred;
                        accountsTable.getItems().add(row);
                    }
                }
                if (!accountsTable.getItems().isEmpty()) {
                    statusLabel.setText(accountsTable.getItems().size() + " Cloudflare account(s) configured");
                } else {
                    statusLabel.setText("No Cloudflare account configured");
                }
            }
        };

        Platform.runLater(refreshAccounts);
        refreshStatusBtn.setOnAction(e -> refreshAccounts.run());
        PermissionGuard.guard(addAccountBtn, Permission.CREDENTIALS_MANAGE, "add Cloudflare accounts",
                () -> showAddCloudflareAccountDialog(refreshAccounts));

        PermissionGuard.guard(editAccountBtn, Permission.CREDENTIALS_MANAGE, "edit Cloudflare accounts", () -> {
            DnsAccountRow selected = accountsTable.getSelectionModel().getSelectedItem();
            if (selected != null && selected.credentials instanceof com.agency.mtacontrol.model.Credentials.CloudflareCredentials cfCred) {
                showEditCloudflareAccountDialog(cfCred, refreshAccounts);
            }
        });

        PermissionGuard.guard(removeAccountBtn, Permission.CREDENTIALS_MANAGE, "remove Cloudflare accounts", () -> {
            DnsAccountRow selected = accountsTable.getSelectionModel().getSelectedItem();
            if (selected != null && selected.credentials != null) {
                confirmAndRemoveCredential("Cloudflare", selected.name, selected.credentials, refreshAccounts);
            }
        });

        VBox.setVgrow(accountsTable, Priority.ALWAYS);
        pane.getChildren().addAll(desc, statusCard, actionBar, accountsTable);
        return pane;
    }

    /**
     * Show dialog to add a Cloudflare account.
     */
    private void showAddCloudflareAccountDialog(Runnable onComplete) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Add Cloudflare Account");
        dialog.setHeaderText("Enter your Cloudflare API token and zone information");
        dialog.initOwner(contentArea.getScene().getWindow());
        dialog.setResizable(true);
        dialog.getDialogPane().setPrefWidth(500);
        dialog.getDialogPane().setPrefHeight(350);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        // Account name
        HBox nameBox = new HBox(12);
        nameBox.setAlignment(Pos.CENTER_LEFT);
        Label nameLabel = new Label("Account Name:");
        nameLabel.setMinWidth(100);
        TextField nameField = new TextField();
        nameField.setPromptText("e.g., My Cloudflare Account");
        HBox.setHgrow(nameField, Priority.ALWAYS);
        nameBox.getChildren().addAll(nameLabel, nameField);

        // API Token
        HBox tokenBox = new HBox(12);
        tokenBox.setAlignment(Pos.CENTER_LEFT);
        Label tokenLabel = new Label("API Token:");
        tokenLabel.setMinWidth(100);
        PasswordField tokenField = new PasswordField();
        tokenField.setPromptText("Cloudflare API token");
        HBox.setHgrow(tokenField, Priority.ALWAYS);
        tokenBox.getChildren().addAll(tokenLabel, tokenField);

        Label tokenHelp = new Label("Get your API token from: https://dash.cloudflare.com/profile/api-tokens");
        tokenHelp.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + AppTheme.PRIMARY + "; -fx-cursor: hand;");

        // Zone ID
        HBox zoneIdBox = new HBox(12);
        zoneIdBox.setAlignment(Pos.CENTER_LEFT);
        Label zoneIdLabel = new Label("Zone ID:");
        zoneIdLabel.setMinWidth(100);
        TextField zoneIdField = new TextField();
        zoneIdField.setPromptText("Zone ID (from domain overview)");
        HBox.setHgrow(zoneIdField, Priority.ALWAYS);
        zoneIdBox.getChildren().addAll(zoneIdLabel, zoneIdField);

        // Zone Name
        HBox zoneNameBox = new HBox(12);
        zoneNameBox.setAlignment(Pos.CENTER_LEFT);
        Label zoneNameLabel = new Label("Zone Name:");
        zoneNameLabel.setMinWidth(100);
        TextField zoneNameField = new TextField();
        zoneNameField.setPromptText("e.g., example.com");
        HBox.setHgrow(zoneNameField, Priority.ALWAYS);
        zoneNameBox.getChildren().addAll(zoneNameLabel, zoneNameField);

        content.getChildren().addAll(nameBox, tokenBox, tokenHelp, zoneIdBox, zoneNameBox);

        ButtonType saveBtn = new ButtonType("Save Account", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtn, cancelBtn);
        dialog.getDialogPane().setContent(content);

        // Use event filter for validation — prevents dialog close on error
        Node saveBtnNode = dialog.getDialogPane().lookupButton(saveBtn);
        saveBtnNode.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String name = nameField.getText().trim();
            String token = tokenField.getText().trim();
            String zoneId = zoneIdField.getText().trim();
            String zoneName = zoneNameField.getText().trim();

            if (token.isEmpty()) {
                DialogUtils.showError("Validation Error", "Missing Required Field", "API Token is required.");
                event.consume();
                return;
            }

            com.agency.mtacontrol.model.Credentials.CloudflareCredentials creds =
                    new com.agency.mtacontrol.model.Credentials.CloudflareCredentials();
            creds.setId(java.util.UUID.randomUUID().toString());
            creds.setLabel(name.isEmpty() ? "Cloudflare Account" : name);
            creds.setApiToken(token);
            creds.setZoneId(zoneId);
            creds.setZoneName(zoneName);

            try {
                saveCredentialsToVault(creds, onComplete);
                DialogUtils.showSuccess("Account Saved", "Cloudflare Account Added",
                        "\"" + creds.getLabel() + "\" has been saved successfully.");
            } catch (Exception ex) {
                DialogUtils.showError("Save Failed", "Could not save account",
                            ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
                event.consume();
            }
        });

        dialog.showAndWait();
    }

    /**
     * Show dialog to edit an existing Cloudflare account.
     */
    private void showEditCloudflareAccountDialog(com.agency.mtacontrol.model.Credentials.CloudflareCredentials cred, Runnable onComplete) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Edit Cloudflare Account");
        dialog.setHeaderText("Update Cloudflare account credentials");
        dialog.initOwner(contentArea.getScene().getWindow());
        dialog.setResizable(true);
        dialog.getDialogPane().setPrefWidth(500);
        dialog.getDialogPane().setPrefHeight(350);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        HBox nameBox = new HBox(12);
        nameBox.setAlignment(Pos.CENTER_LEFT);
        Label nameLabel = new Label("Account Name:");
        nameLabel.setMinWidth(100);
        TextField nameField = new TextField(cred.getLabel() != null ? cred.getLabel() : "");
        HBox.setHgrow(nameField, Priority.ALWAYS);
        nameBox.getChildren().addAll(nameLabel, nameField);

        HBox tokenBox = new HBox(12);
        tokenBox.setAlignment(Pos.CENTER_LEFT);
        Label tokenLabel = new Label("API Token:");
        tokenLabel.setMinWidth(100);
        PasswordField tokenField = new PasswordField();
        tokenField.setText(cred.getApiToken() != null ? cred.getApiToken() : "");
        HBox.setHgrow(tokenField, Priority.ALWAYS);
        tokenBox.getChildren().addAll(tokenLabel, tokenField);

        HBox zoneIdBox = new HBox(12);
        zoneIdBox.setAlignment(Pos.CENTER_LEFT);
        Label zoneIdLabel = new Label("Zone ID:");
        zoneIdLabel.setMinWidth(100);
        TextField zoneIdField = new TextField(cred.getZoneId() != null ? cred.getZoneId() : "");
        HBox.setHgrow(zoneIdField, Priority.ALWAYS);
        zoneIdBox.getChildren().addAll(zoneIdLabel, zoneIdField);

        HBox zoneNameBox = new HBox(12);
        zoneNameBox.setAlignment(Pos.CENTER_LEFT);
        Label zoneNameLabel = new Label("Zone Name:");
        zoneNameLabel.setMinWidth(100);
        TextField zoneNameField = new TextField(cred.getZoneName() != null ? cred.getZoneName() : "");
        HBox.setHgrow(zoneNameField, Priority.ALWAYS);
        zoneNameBox.getChildren().addAll(zoneNameLabel, zoneNameField);

        content.getChildren().addAll(nameBox, tokenBox, zoneIdBox, zoneNameBox);

        ButtonType saveBtn = new ButtonType("Save Changes", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtn, cancelBtn);
        dialog.getDialogPane().setContent(content);

        Node saveBtnNode = dialog.getDialogPane().lookupButton(saveBtn);
        saveBtnNode.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String token = tokenField.getText().trim();
            if (token.isEmpty()) {
                DialogUtils.showError("Validation Error", "Missing Required Field", "API Token is required.");
                event.consume();
                return;
            }
            cred.setLabel(nameField.getText().trim().isEmpty() ? "Cloudflare Account" : nameField.getText().trim());
            cred.setApiToken(token);
            cred.setZoneId(zoneIdField.getText().trim());
            cred.setZoneName(zoneNameField.getText().trim());
            try {
                updateCredentialInVault(onComplete);
                DialogUtils.showSuccess("Account Updated", "Cloudflare Account Updated",
                        "\"" + cred.getLabel() + "\" has been updated successfully.");
            } catch (Exception ex) {
                DialogUtils.showError("Save Failed", "Could not update account",
                            ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
                event.consume();
            }
        });

        dialog.showAndWait();
    }

    // ==================== Namecheap Account Management ====================

    /**
     * Build Namecheap account management pane.
     */
    private Pane buildNamecheapAccountPane() {
        VBox pane = new VBox(16);
        pane.setPadding(new Insets(16));

        Label desc = new Label("Manage Namecheap accounts for DNS management. Requires API access to be enabled in your Namecheap account.");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(desc, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        desc.setWrapText(true);

        // Account status card
        VBox statusCard = new VBox(0);
        statusCard.getStyleClass().add("card-status");

        HBox statusHeader = new HBox();
        statusHeader.setPadding(new Insets(12));
        statusHeader.getStyleClass().add("section-status-header");
        Label statusTitle = new Label("Account Status");
        statusTitle.getStyleClass().add("label-section-header");
        statusHeader.getChildren().add(statusTitle);

        VBox statusContent = new VBox(8);
        statusContent.setPadding(new Insets(12));
        Label statusLabel = new Label("No Namecheap account configured");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        statusContent.getChildren().add(statusLabel);
        statusCard.getChildren().addAll(statusHeader, statusContent);

        // Action buttons
        HBox actionBar = new HBox(12);
        actionBar.setAlignment(Pos.CENTER_LEFT);

        Button addAccountBtn = new Button("Add Namecheap Account");
        addAccountBtn.getStyleClass().addAll("button", "button-primary");
        FontIcon addIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addIcon.setIconSize(12);
        addIcon.setIconColor(Color.WHITE);
        addAccountBtn.setGraphic(addIcon);

        Button refreshStatusBtn = new Button("Refresh Status");
        refreshStatusBtn.getStyleClass().add("button");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(12);
        refreshStatusBtn.setGraphic(refreshIcon);

        Button editAccountBtn = new Button("Edit Account");
        editAccountBtn.getStyleClass().add("button");
        editAccountBtn.setDisable(true);
        FontIcon editIcon2 = new FontIcon(FontAwesomeSolid.PEN);
        editIcon2.setIconSize(12);
        editAccountBtn.setGraphic(editIcon2);

        Button removeAccountBtn = new Button("Remove Account");
        removeAccountBtn.getStyleClass().add("button");
        removeAccountBtn.getStyleClass().add("button-danger-text");
        removeAccountBtn.setDisable(true);

        actionBar.getChildren().addAll(addAccountBtn, refreshStatusBtn, editAccountBtn, removeAccountBtn);

        // Accounts table
        TableView<DnsAccountRow> accountsTable = new TableView<>();
        accountsTable.setPlaceholder(EmptyState.emptyTable("Namecheap accounts").compact());
        accountsTable.setPrefHeight(200);
        accountsTable.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);

        TableColumn<DnsAccountRow, String> nameCol = new TableColumn<>("Account Name");
        nameCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().name));
        nameCol.setPrefWidth(180);

        TableColumn<DnsAccountRow, String> userCol = new TableColumn<>("Username");
        userCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().username));
        userCol.setPrefWidth(200);

        TableColumn<DnsAccountRow, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().status));
        statusCol.setPrefWidth(100);
        statusCol.setCellFactory(col -> createStatusCell());

        accountsTable.getColumns().addAll(nameCol, userCol, statusCol);
        accountsTable.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        accountsTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            boolean hasSelection = newVal != null;
            editAccountBtn.setDisable(!hasSelection);
            removeAccountBtn.setDisable(!hasSelection);
        });

        // Load accounts
        Runnable refreshAccounts = () -> {
            accountsTable.getItems().clear();
            com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
            if (vault != null && vault.getVisibleCredentials() != null) {
                for (com.agency.mtacontrol.model.Credentials cred : vault.getVisibleCredentials()) {
                    if (cred instanceof com.agency.mtacontrol.model.Credentials.NamecheapCredentials) {
                        com.agency.mtacontrol.model.Credentials.NamecheapCredentials ncCred =
                                (com.agency.mtacontrol.model.Credentials.NamecheapCredentials) cred;
                        DnsAccountRow row = new DnsAccountRow();
                        row.name = ncCred.getLabel() != null ? ncCred.getLabel() : "Namecheap Account";
                        row.username = ncCred.getUsername() != null ? ncCred.getUsername() : "(not set)";
                        row.status = "Configured";
                        row.credentials = ncCred;
                        accountsTable.getItems().add(row);
                    }
                }
                if (!accountsTable.getItems().isEmpty()) {
                    statusLabel.setText(accountsTable.getItems().size() + " Namecheap account(s) configured");
                } else {
                    statusLabel.setText("No Namecheap account configured");
                }
            }
        };

        Platform.runLater(refreshAccounts);
        refreshStatusBtn.setOnAction(e -> refreshAccounts.run());
        PermissionGuard.guard(addAccountBtn, Permission.CREDENTIALS_MANAGE, "add Namecheap accounts",
                () -> showAddNamecheapAccountDialog(refreshAccounts));

        PermissionGuard.guard(editAccountBtn, Permission.CREDENTIALS_MANAGE, "edit Namecheap accounts", () -> {
            DnsAccountRow selected = accountsTable.getSelectionModel().getSelectedItem();
            if (selected != null && selected.credentials instanceof com.agency.mtacontrol.model.Credentials.NamecheapCredentials ncCred) {
                showEditNamecheapAccountDialog(ncCred, refreshAccounts);
            }
        });

        PermissionGuard.guard(removeAccountBtn, Permission.CREDENTIALS_MANAGE, "remove Namecheap accounts", () -> {
            DnsAccountRow selected = accountsTable.getSelectionModel().getSelectedItem();
            if (selected != null && selected.credentials != null) {
                confirmAndRemoveCredential("Namecheap", selected.name, selected.credentials, refreshAccounts);
            }
        });

        VBox.setVgrow(accountsTable, Priority.ALWAYS);
        pane.getChildren().addAll(desc, statusCard, actionBar, accountsTable);
        return pane;
    }

    /**
     * Show dialog to add a Namecheap account.
     */
    private void showAddNamecheapAccountDialog(Runnable onComplete) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Add Namecheap Account");
        dialog.setHeaderText("Enter your Namecheap API credentials");
        dialog.initOwner(contentArea.getScene().getWindow());
        dialog.setResizable(true);
        dialog.getDialogPane().setPrefWidth(500);
        dialog.getDialogPane().setPrefHeight(380);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        // Account name
        HBox nameBox = new HBox(12);
        nameBox.setAlignment(Pos.CENTER_LEFT);
        Label nameLabel = new Label("Account Name:");
        nameLabel.setMinWidth(100);
        TextField nameField = new TextField();
        nameField.setPromptText("e.g., My Namecheap Account");
        HBox.setHgrow(nameField, Priority.ALWAYS);
        nameBox.getChildren().addAll(nameLabel, nameField);

        // API User
        HBox apiUserBox = new HBox(12);
        apiUserBox.setAlignment(Pos.CENTER_LEFT);
        Label apiUserLabel = new Label("API User:");
        apiUserLabel.setMinWidth(100);
        TextField apiUserField = new TextField();
        apiUserField.setPromptText("API username");
        HBox.setHgrow(apiUserField, Priority.ALWAYS);
        apiUserBox.getChildren().addAll(apiUserLabel, apiUserField);

        // Username
        HBox usernameBox = new HBox(12);
        usernameBox.setAlignment(Pos.CENTER_LEFT);
        Label usernameLabel = new Label("Username:");
        usernameLabel.setMinWidth(100);
        TextField usernameField = new TextField();
        usernameField.setPromptText("Namecheap username");
        HBox.setHgrow(usernameField, Priority.ALWAYS);
        usernameBox.getChildren().addAll(usernameLabel, usernameField);

        // API Key
        HBox apiKeyBox = new HBox(12);
        apiKeyBox.setAlignment(Pos.CENTER_LEFT);
        Label apiKeyLabel = new Label("API Key:");
        apiKeyLabel.setMinWidth(100);
        PasswordField apiKeyField = new PasswordField();
        apiKeyField.setPromptText("Namecheap API key");
        HBox.setHgrow(apiKeyField, Priority.ALWAYS);
        apiKeyBox.getChildren().addAll(apiKeyLabel, apiKeyField);

        // Client IP
        HBox clientIpBox = new HBox(12);
        clientIpBox.setAlignment(Pos.CENTER_LEFT);
        Label clientIpLabel = new Label("Client IP:");
        clientIpLabel.setMinWidth(100);
        TextField clientIpField = new TextField();
        clientIpField.setPromptText("Your whitelisted IP address");
        HBox.setHgrow(clientIpField, Priority.ALWAYS);
        clientIpBox.getChildren().addAll(clientIpLabel, clientIpField);

        Label helpLabel = new Label("Enable API access and whitelist your IP at: Profile → Tools → API Access");
        helpLabel.getStyleClass().add("label-helper");
        helpLabel.setWrapText(true);

        content.getChildren().addAll(nameBox, apiUserBox, usernameBox, apiKeyBox, clientIpBox, helpLabel);

        ButtonType saveBtn = new ButtonType("Save Account", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtn, cancelBtn);
        dialog.getDialogPane().setContent(content);

        Node saveBtnNode = dialog.getDialogPane().lookupButton(saveBtn);
        saveBtnNode.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String name = nameField.getText().trim();
            String apiUser = apiUserField.getText().trim();
            String username = usernameField.getText().trim();
            String apiKey = apiKeyField.getText().trim();
            String clientIp = clientIpField.getText().trim();

            if (apiKey.isEmpty() || apiUser.isEmpty()) {
                DialogUtils.showError("Validation Error", "Missing Required Fields", "API User and API Key are required.");
                event.consume();
                return;
            }

            com.agency.mtacontrol.model.Credentials.NamecheapCredentials creds =
                    new com.agency.mtacontrol.model.Credentials.NamecheapCredentials();
            creds.setId(java.util.UUID.randomUUID().toString());
            creds.setLabel(name.isEmpty() ? "Namecheap Account" : name);
            creds.setApiUser(apiUser);
            creds.setUsername(username);
            creds.setApiKey(apiKey);
            creds.setClientIp(clientIp);

            try {
                saveCredentialsToVault(creds, onComplete);
                DialogUtils.showSuccess("Account Saved", "Namecheap Account Added",
                        "\"" + creds.getLabel() + "\" has been saved successfully.");
            } catch (Exception ex) {
                DialogUtils.showError("Save Failed", "Could not save account",
                            ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
                event.consume();
            }
        });

        dialog.showAndWait();
    }

    /**
     * Show dialog to edit an existing Namecheap account.
     */
    private void showEditNamecheapAccountDialog(com.agency.mtacontrol.model.Credentials.NamecheapCredentials cred, Runnable onComplete) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Edit Namecheap Account");
        dialog.setHeaderText("Update Namecheap account credentials");
        dialog.initOwner(contentArea.getScene().getWindow());
        dialog.setResizable(true);
        dialog.getDialogPane().setPrefWidth(500);
        dialog.getDialogPane().setPrefHeight(380);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        HBox nameBox = new HBox(12);
        nameBox.setAlignment(Pos.CENTER_LEFT);
        Label nameLabel = new Label("Account Name:");
        nameLabel.setMinWidth(100);
        TextField nameField = new TextField(cred.getLabel() != null ? cred.getLabel() : "");
        HBox.setHgrow(nameField, Priority.ALWAYS);
        nameBox.getChildren().addAll(nameLabel, nameField);

        HBox apiUserBox = new HBox(12);
        apiUserBox.setAlignment(Pos.CENTER_LEFT);
        Label apiUserLabel = new Label("API User:");
        apiUserLabel.setMinWidth(100);
        TextField apiUserField = new TextField(cred.getApiUser() != null ? cred.getApiUser() : "");
        HBox.setHgrow(apiUserField, Priority.ALWAYS);
        apiUserBox.getChildren().addAll(apiUserLabel, apiUserField);

        HBox usernameBox = new HBox(12);
        usernameBox.setAlignment(Pos.CENTER_LEFT);
        Label usernameLabel = new Label("Username:");
        usernameLabel.setMinWidth(100);
        TextField usernameField = new TextField(cred.getUsername() != null ? cred.getUsername() : "");
        HBox.setHgrow(usernameField, Priority.ALWAYS);
        usernameBox.getChildren().addAll(usernameLabel, usernameField);

        HBox apiKeyBox = new HBox(12);
        apiKeyBox.setAlignment(Pos.CENTER_LEFT);
        Label apiKeyLabel = new Label("API Key:");
        apiKeyLabel.setMinWidth(100);
        PasswordField apiKeyField = new PasswordField();
        apiKeyField.setText(cred.getApiKey() != null ? cred.getApiKey() : "");
        HBox.setHgrow(apiKeyField, Priority.ALWAYS);
        apiKeyBox.getChildren().addAll(apiKeyLabel, apiKeyField);

        HBox clientIpBox = new HBox(12);
        clientIpBox.setAlignment(Pos.CENTER_LEFT);
        Label clientIpLabel = new Label("Client IP:");
        clientIpLabel.setMinWidth(100);
        TextField clientIpField = new TextField(cred.getClientIp() != null ? cred.getClientIp() : "");
        HBox.setHgrow(clientIpField, Priority.ALWAYS);
        clientIpBox.getChildren().addAll(clientIpLabel, clientIpField);

        content.getChildren().addAll(nameBox, apiUserBox, usernameBox, apiKeyBox, clientIpBox);

        ButtonType saveBtn = new ButtonType("Save Changes", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtn, cancelBtn);
        dialog.getDialogPane().setContent(content);

        Node saveBtnNode = dialog.getDialogPane().lookupButton(saveBtn);
        saveBtnNode.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String apiUser = apiUserField.getText().trim();
            String apiKey = apiKeyField.getText().trim();
            if (apiKey.isEmpty() || apiUser.isEmpty()) {
                DialogUtils.showError("Validation Error", "Missing Required Fields", "API User and API Key are required.");
                event.consume();
                return;
            }
            cred.setLabel(nameField.getText().trim().isEmpty() ? "Namecheap Account" : nameField.getText().trim());
            cred.setApiUser(apiUser);
            cred.setUsername(usernameField.getText().trim());
            cred.setApiKey(apiKey);
            cred.setClientIp(clientIpField.getText().trim());
            try {
                updateCredentialInVault(onComplete);
                DialogUtils.showSuccess("Account Updated", "Namecheap Account Updated",
                        "\"" + cred.getLabel() + "\" has been updated successfully.");
            } catch (Exception ex) {
                DialogUtils.showError("Save Failed", "Could not update account",
                            ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
                event.consume();
            }
        });

        dialog.showAndWait();
    }

    // ==================== GoDaddy Account Management ====================

    /**
     * Build GoDaddy account management pane.
     */
    private Pane buildGodaddyAccountPane() {
        VBox pane = new VBox(16);
        pane.setPadding(new Insets(16));

        Label desc = new Label("Manage GoDaddy accounts for DNS management. Create API keys from your GoDaddy developer portal.");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(desc, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        desc.setWrapText(true);

        // Account status card
        VBox statusCard = new VBox(0);
        statusCard.getStyleClass().add("card-status");

        HBox statusHeader = new HBox();
        statusHeader.setPadding(new Insets(12));
        statusHeader.getStyleClass().add("section-status-header");
        Label statusTitle = new Label("Account Status");
        statusTitle.getStyleClass().add("label-section-header");
        statusHeader.getChildren().add(statusTitle);

        VBox statusContent = new VBox(8);
        statusContent.setPadding(new Insets(12));
        Label statusLabel = new Label("No GoDaddy account configured");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        statusContent.getChildren().add(statusLabel);
        statusCard.getChildren().addAll(statusHeader, statusContent);

        // Action buttons
        HBox actionBar = new HBox(12);
        actionBar.setAlignment(Pos.CENTER_LEFT);

        Button addAccountBtn = new Button("Add GoDaddy Account");
        addAccountBtn.getStyleClass().addAll("button", "button-primary");
        FontIcon addIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addIcon.setIconSize(12);
        addIcon.setIconColor(Color.WHITE);
        addAccountBtn.setGraphic(addIcon);

        Button refreshStatusBtn = new Button("Refresh Status");
        refreshStatusBtn.getStyleClass().add("button");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(12);
        refreshStatusBtn.setGraphic(refreshIcon);

        Button editAccountBtn = new Button("Edit Account");
        editAccountBtn.getStyleClass().add("button");
        editAccountBtn.setDisable(true);
        FontIcon editIcon3 = new FontIcon(FontAwesomeSolid.PEN);
        editIcon3.setIconSize(12);
        editAccountBtn.setGraphic(editIcon3);

        Button removeAccountBtn = new Button("Remove Account");
        removeAccountBtn.getStyleClass().add("button");
        removeAccountBtn.getStyleClass().add("button-danger-text");
        removeAccountBtn.setDisable(true);

        actionBar.getChildren().addAll(addAccountBtn, refreshStatusBtn, editAccountBtn, removeAccountBtn);

        // Accounts table
        TableView<DnsAccountRow> accountsTable = new TableView<>();
        accountsTable.setPlaceholder(EmptyState.emptyTable("GoDaddy accounts").compact());
        accountsTable.setPrefHeight(200);
        accountsTable.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);

        TableColumn<DnsAccountRow, String> nameCol = new TableColumn<>("Account Name");
        nameCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().name));
        nameCol.setPrefWidth(180);

        TableColumn<DnsAccountRow, String> domainCol = new TableColumn<>("Domain");
        domainCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().zone));
        domainCol.setPrefWidth(200);

        TableColumn<DnsAccountRow, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().status));
        statusCol.setPrefWidth(100);
        statusCol.setCellFactory(col -> createStatusCell());

        accountsTable.getColumns().addAll(nameCol, domainCol, statusCol);
        accountsTable.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        accountsTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            boolean hasSelection = newVal != null;
            editAccountBtn.setDisable(!hasSelection);
            removeAccountBtn.setDisable(!hasSelection);
        });

        // Load accounts
        Runnable refreshAccounts = () -> {
            accountsTable.getItems().clear();
            com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
            if (vault != null && vault.getVisibleCredentials() != null) {
                for (com.agency.mtacontrol.model.Credentials cred : vault.getVisibleCredentials()) {
                    if (cred instanceof com.agency.mtacontrol.model.Credentials.GodaddyCredentials) {
                        com.agency.mtacontrol.model.Credentials.GodaddyCredentials gdCred =
                                (com.agency.mtacontrol.model.Credentials.GodaddyCredentials) cred;
                        DnsAccountRow row = new DnsAccountRow();
                        row.name = gdCred.getLabel() != null ? gdCred.getLabel() : "GoDaddy Account";
                        row.zone = gdCred.getDomain() != null ? gdCred.getDomain() : "(not set)";
                        row.status = "Configured";
                        row.credentials = gdCred;
                        accountsTable.getItems().add(row);
                    }
                }
                if (!accountsTable.getItems().isEmpty()) {
                    statusLabel.setText(accountsTable.getItems().size() + " GoDaddy account(s) configured");
                } else {
                    statusLabel.setText("No GoDaddy account configured");
                }
            }
        };

        Platform.runLater(refreshAccounts);
        refreshStatusBtn.setOnAction(e -> refreshAccounts.run());
        PermissionGuard.guard(addAccountBtn, Permission.CREDENTIALS_MANAGE, "add GoDaddy accounts",
                () -> showAddGodaddyAccountDialog(refreshAccounts));

        PermissionGuard.guard(editAccountBtn, Permission.CREDENTIALS_MANAGE, "edit GoDaddy accounts", () -> {
            DnsAccountRow selected = accountsTable.getSelectionModel().getSelectedItem();
            if (selected != null && selected.credentials instanceof com.agency.mtacontrol.model.Credentials.GodaddyCredentials gdCred) {
                showEditGodaddyAccountDialog(gdCred, refreshAccounts);
            }
        });

        PermissionGuard.guard(removeAccountBtn, Permission.CREDENTIALS_MANAGE, "remove GoDaddy accounts", () -> {
            DnsAccountRow selected = accountsTable.getSelectionModel().getSelectedItem();
            if (selected != null && selected.credentials != null) {
                confirmAndRemoveCredential("GoDaddy", selected.name, selected.credentials, refreshAccounts);
            }
        });

        VBox.setVgrow(accountsTable, Priority.ALWAYS);
        pane.getChildren().addAll(desc, statusCard, actionBar, accountsTable);
        return pane;
    }

    /**
     * Show dialog to add a GoDaddy account.
     */
    private void showAddGodaddyAccountDialog(Runnable onComplete) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Add GoDaddy Account");
        dialog.setHeaderText("Enter your GoDaddy API credentials");
        dialog.initOwner(contentArea.getScene().getWindow());
        dialog.setResizable(true);
        dialog.getDialogPane().setPrefWidth(500);
        dialog.getDialogPane().setPrefHeight(300);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        // Account name
        HBox nameBox = new HBox(12);
        nameBox.setAlignment(Pos.CENTER_LEFT);
        Label nameLabel = new Label("Account Name:");
        nameLabel.setMinWidth(100);
        TextField nameField = new TextField();
        nameField.setPromptText("e.g., My GoDaddy Account");
        HBox.setHgrow(nameField, Priority.ALWAYS);
        nameBox.getChildren().addAll(nameLabel, nameField);

        // API Key
        HBox apiKeyBox = new HBox(12);
        apiKeyBox.setAlignment(Pos.CENTER_LEFT);
        Label apiKeyLabel = new Label("API Key:");
        apiKeyLabel.setMinWidth(100);
        TextField apiKeyField = new TextField();
        apiKeyField.setPromptText("GoDaddy API key");
        HBox.setHgrow(apiKeyField, Priority.ALWAYS);
        apiKeyBox.getChildren().addAll(apiKeyLabel, apiKeyField);

        // API Secret
        HBox apiSecretBox = new HBox(12);
        apiSecretBox.setAlignment(Pos.CENTER_LEFT);
        Label apiSecretLabel = new Label("API Secret:");
        apiSecretLabel.setMinWidth(100);
        PasswordField apiSecretField = new PasswordField();
        apiSecretField.setPromptText("GoDaddy API secret");
        HBox.setHgrow(apiSecretField, Priority.ALWAYS);
        apiSecretBox.getChildren().addAll(apiSecretLabel, apiSecretField);

        // Domain
        HBox domainBox = new HBox(12);
        domainBox.setAlignment(Pos.CENTER_LEFT);
        Label domainLabel = new Label("Domain:");
        domainLabel.setMinWidth(100);
        TextField domainField = new TextField();
        domainField.setPromptText("e.g., example.com");
        HBox.setHgrow(domainField, Priority.ALWAYS);
        domainBox.getChildren().addAll(domainLabel, domainField);

        Label helpLabel = new Label("Create API keys at: https://developer.godaddy.com/keys");
        helpLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + AppTheme.PRIMARY + "; -fx-cursor: hand;");

        content.getChildren().addAll(nameBox, apiKeyBox, apiSecretBox, domainBox, helpLabel);

        ButtonType saveBtn = new ButtonType("Save Account", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtn, cancelBtn);
        dialog.getDialogPane().setContent(content);

        Node saveBtnNode = dialog.getDialogPane().lookupButton(saveBtn);
        saveBtnNode.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String name = nameField.getText().trim();
            String apiKey = apiKeyField.getText().trim();
            String apiSecret = apiSecretField.getText().trim();
            String domain = domainField.getText().trim();

            if (apiKey.isEmpty() || apiSecret.isEmpty()) {
                DialogUtils.showError("Validation Error", "Missing Required Fields", "API Key and API Secret are required.");
                event.consume();
                return;
            }
            if (domain.isEmpty()) {
                DialogUtils.showError("Validation Error", "Missing Required Field", "Domain is required.");
                event.consume();
                return;
            }

            com.agency.mtacontrol.model.Credentials.GodaddyCredentials creds =
                    new com.agency.mtacontrol.model.Credentials.GodaddyCredentials();
            creds.setId(java.util.UUID.randomUUID().toString());
            creds.setLabel(name.isEmpty() ? "GoDaddy Account" : name);
            creds.setApiKey(apiKey);
            creds.setApiSecret(apiSecret);
            creds.setDomain(domain);

            try {
                saveCredentialsToVault(creds, onComplete);
                DialogUtils.showSuccess("Account Saved", "GoDaddy Account Added",
                        "\"" + creds.getLabel() + "\" has been saved successfully.");
            } catch (Exception ex) {
                DialogUtils.showError("Save Failed", "Could not save account",
                            ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
                event.consume();
            }
        });

        dialog.showAndWait();
    }

    /**
     * Show dialog to edit an existing GoDaddy account.
     */
    private void showEditGodaddyAccountDialog(com.agency.mtacontrol.model.Credentials.GodaddyCredentials cred, Runnable onComplete) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Edit GoDaddy Account");
        dialog.setHeaderText("Update GoDaddy account credentials");
        dialog.initOwner(contentArea.getScene().getWindow());
        dialog.setResizable(true);
        dialog.getDialogPane().setPrefWidth(500);
        dialog.getDialogPane().setPrefHeight(350);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        HBox nameBox = new HBox(12);
        nameBox.setAlignment(Pos.CENTER_LEFT);
        Label nameLabel = new Label("Account Name:");
        nameLabel.setMinWidth(100);
        TextField nameField = new TextField(cred.getLabel() != null ? cred.getLabel() : "");
        HBox.setHgrow(nameField, Priority.ALWAYS);
        nameBox.getChildren().addAll(nameLabel, nameField);

        HBox apiKeyBox = new HBox(12);
        apiKeyBox.setAlignment(Pos.CENTER_LEFT);
        Label apiKeyLabel = new Label("API Key:");
        apiKeyLabel.setMinWidth(100);
        TextField apiKeyField = new TextField(cred.getApiKey() != null ? cred.getApiKey() : "");
        HBox.setHgrow(apiKeyField, Priority.ALWAYS);
        apiKeyBox.getChildren().addAll(apiKeyLabel, apiKeyField);

        HBox apiSecretBox = new HBox(12);
        apiSecretBox.setAlignment(Pos.CENTER_LEFT);
        Label apiSecretLabel = new Label("API Secret:");
        apiSecretLabel.setMinWidth(100);
        PasswordField apiSecretField = new PasswordField();
        apiSecretField.setText(cred.getApiSecret() != null ? cred.getApiSecret() : "");
        HBox.setHgrow(apiSecretField, Priority.ALWAYS);
        apiSecretBox.getChildren().addAll(apiSecretLabel, apiSecretField);

        HBox domainBox = new HBox(12);
        domainBox.setAlignment(Pos.CENTER_LEFT);
        Label domainLabel = new Label("Domain:");
        domainLabel.setMinWidth(100);
        TextField domainField = new TextField(cred.getDomain() != null ? cred.getDomain() : "");
        HBox.setHgrow(domainField, Priority.ALWAYS);
        domainBox.getChildren().addAll(domainLabel, domainField);

        content.getChildren().addAll(nameBox, apiKeyBox, apiSecretBox, domainBox);

        ButtonType saveBtn = new ButtonType("Save Changes", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtn, cancelBtn);
        dialog.getDialogPane().setContent(content);

        Node saveBtnNode = dialog.getDialogPane().lookupButton(saveBtn);
        saveBtnNode.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String apiKey = apiKeyField.getText().trim();
            String apiSecret = apiSecretField.getText().trim();
            String domain = domainField.getText().trim();
            if (apiKey.isEmpty() || apiSecret.isEmpty()) {
                DialogUtils.showError("Validation Error", "Missing Required Fields", "API Key and API Secret are required.");
                event.consume();
                return;
            }
            if (domain.isEmpty()) {
                DialogUtils.showError("Validation Error", "Missing Required Field", "Domain is required.");
                event.consume();
                return;
            }
            cred.setLabel(nameField.getText().trim().isEmpty() ? "GoDaddy Account" : nameField.getText().trim());
            cred.setApiKey(apiKey);
            cred.setApiSecret(apiSecret);
            cred.setDomain(domain);
            try {
                updateCredentialInVault(onComplete);
                DialogUtils.showSuccess("Account Updated", "GoDaddy Account Updated",
                        "\"" + cred.getLabel() + "\" has been updated successfully.");
            } catch (Exception ex) {
                DialogUtils.showError("Save Failed", "Could not update account",
                            ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
                event.consume();
            }
        });

        dialog.showAndWait();
    }

    // ==================== Shared DNS Account Helpers ====================

    /**
     * Helper class for DNS account table rows.
     */
    private static class DnsAccountRow {
        String name;
        String zone;
        String username;
        String status;
        com.agency.mtacontrol.model.Credentials credentials;
    }

    /**
     * Create a status cell with color coding.
     */
    private TableCell<DnsAccountRow, String> createStatusCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    if ("Configured".equals(item) || "Active".equals(item)) {
                        getStyleClass().add("text-success-dark");
                    } else if ("Error".equals(item)) {
                        getStyleClass().add("text-danger");
                    } else {
                        getStyleClass().add("text-neutral-dark");
                    }
                }
            }
        };
    }

    /**
     * Save credentials to vault. Throws RuntimeException on failure so callers can handle it.
     */
    private void saveCredentialsToVault(com.agency.mtacontrol.model.Credentials credentials, Runnable onComplete) {
        com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
        if (vault == null) {
            throw new RuntimeException("Vault is not available. Please unlock the vault first.");
        }
        vault.addCredential(credentials);
        try {
            vaultService.saveCurrentVaultAsync();
            log.info("Saved credentials: {}", credentials.getLabel());
            if (onComplete != null) {
                onComplete.run();
            }
        } catch (Exception e) {
            log.error("Failed to save credentials", e);
            throw new RuntimeException("Failed to save credentials: " + e.getMessage(), e);
        }
    }

    /**
     * Update an existing credential in the vault and save. Throws RuntimeException on failure.
     */
    private void updateCredentialInVault(Runnable onComplete) {
        try {
            vaultService.saveCurrentVaultAsync();
            log.info("Updated credential in vault");
            if (onComplete != null) {
                onComplete.run();
            }
        } catch (Exception e) {
            log.error("Failed to save vault after credential update", e);
            throw new RuntimeException("Failed to save changes: " + e.getMessage(), e);
        }
    }

    /**
     * Confirm and remove a credential from vault.
     */
    private void confirmAndRemoveCredential(String provider, String accountName,
                                            com.agency.mtacontrol.model.Credentials credentials,
                                            Runnable onComplete) {
        if (ConfirmationDialog.showDeleteConfirmation(provider + " account: " + accountName)) {
            com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
            if (vault != null) {
                vault.removeCredential(credentials);
                try {
                    vaultService.saveCurrentVaultAsync();
                    log.info("Removed {} credentials: {}", provider, accountName);
                    if (onComplete != null) {
                        onComplete.run();
                    }
                } catch (Exception e) {
                    showError("Failed to save vault: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Build DeSec account management pane.
     */
    private Pane buildDesecAccountPane() {
        VBox pane = new VBox(16);
        pane.setPadding(new Insets(16));

        Label desc = new Label("Manage DeSec accounts for reverse DNS (PTR records). Free accounts allow 1 domain.");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(desc, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        desc.setWrapText(true);

        // Account status card
        VBox statusCard = new VBox(0);
        statusCard.getStyleClass().add("card");
        statusCard.getStyleClass().add("card-status");

        HBox statusHeader = new HBox();
        statusHeader.setPadding(new Insets(12));
        statusHeader.getStyleClass().add("section-status-header");
        Label statusTitle = new Label("Account Status");
        statusTitle.getStyleClass().add("label-section-header");
        statusHeader.getChildren().add(statusTitle);

        VBox statusContent = new VBox(8);
        statusContent.setPadding(new Insets(12));

        Label statusLabel = new Label("No DeSec account configured");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);

        Label domainLabel = new Label("");
        domainLabel.getStyleClass().addAll("text-primary-color","text-bold");

        statusContent.getChildren().addAll(statusLabel, domainLabel);
        statusCard.getChildren().addAll(statusHeader, statusContent);

        // Action buttons
        HBox actionBar = new HBox(12);
        actionBar.setAlignment(Pos.CENTER_LEFT);

        Button addAccountBtn = new Button("Add DeSec Account");
        addAccountBtn.getStyleClass().addAll("button", "button-primary");
        FontIcon addIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addIcon.setIconSize(12);
        addIcon.setIconColor(Color.WHITE);
        addAccountBtn.setGraphic(addIcon);

        Button refreshStatusBtn = new Button("Refresh Status");
        refreshStatusBtn.getStyleClass().add("button");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(12);
        refreshStatusBtn.setGraphic(refreshIcon);

        Button editAccountBtn = new Button("Edit Account");
        editAccountBtn.getStyleClass().add("button");
        editAccountBtn.setDisable(true);
        FontIcon editIcon4 = new FontIcon(FontAwesomeSolid.PEN);
        editIcon4.setIconSize(12);
        editAccountBtn.setGraphic(editIcon4);

        Button changeDomainBtn = new Button("Change Domain");
        changeDomainBtn.getStyleClass().add("button");
        changeDomainBtn.setDisable(true);

        Button removeAccountBtn = new Button("Remove Account");
        removeAccountBtn.getStyleClass().add("button");
        removeAccountBtn.getStyleClass().add("button-danger-text");
        removeAccountBtn.setDisable(true);

        actionBar.getChildren().addAll(addAccountBtn, refreshStatusBtn, editAccountBtn, changeDomainBtn, removeAccountBtn);

        // Accounts table
        TableView<DesecAccountRow> accountsTable = new TableView<>();
        accountsTable.setPlaceholder(EmptyState.emptyTable("DeSec accounts").compact());
        accountsTable.setPrefHeight(200);
        accountsTable.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);

        TableColumn<DesecAccountRow, String> nameCol = new TableColumn<>("Account Name");
        nameCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().name));
        nameCol.setPrefWidth(150);

        TableColumn<DesecAccountRow, String> emailCol = new TableColumn<>("Email");
        emailCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().email));
        emailCol.setPrefWidth(200);

        TableColumn<DesecAccountRow, String> domainCol = new TableColumn<>("Domain");
        domainCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().domain));
        domainCol.setPrefWidth(250);

        TableColumn<DesecAccountRow, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().status));
        statusCol.setPrefWidth(100);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    if ("Active".equals(item)) {
                        getStyleClass().add("text-success-dark");
                    } else if ("Error".equals(item)) {
                        getStyleClass().add("text-danger");
                    } else {
                        getStyleClass().add("text-neutral-dark");
                    }
                }
            }
        });

        accountsTable.getColumns().addAll(nameCol, emailCol, domainCol, statusCol);
        accountsTable.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        // Enable/disable buttons based on selection
        accountsTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            boolean hasSelection = newVal != null;
            editAccountBtn.setDisable(!hasSelection);
            changeDomainBtn.setDisable(!hasSelection);
            removeAccountBtn.setDisable(!hasSelection);
        });

        // Load accounts and refresh status
        Runnable refreshAccounts = () -> {
            accountsTable.getItems().clear();
            com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
            if (vault != null && vault.getVisibleCredentials() != null) {
                com.agency.mtacontrol.service.dns.DesecAccountManager manager = new com.agency.mtacontrol.service.dns.DesecAccountManager();

                for (com.agency.mtacontrol.model.Credentials cred : vault.getVisibleCredentials()) {
                    if (cred instanceof com.agency.mtacontrol.model.Credentials.DesecCredentials) {
                        com.agency.mtacontrol.model.Credentials.DesecCredentials desecCred =
                                (com.agency.mtacontrol.model.Credentials.DesecCredentials) cred;

                        DesecAccountRow row = new DesecAccountRow();
                        row.name = desecCred.getLabel() != null ? desecCred.getLabel() : "DeSec Account";
                        row.credentials = desecCred;

                        // Get account status in background
                        javafx.concurrent.Task<com.agency.mtacontrol.service.dns.DesecAccountManager.AccountStatus> task =
                                new javafx.concurrent.Task<>() {
                                    @Override
                                    protected com.agency.mtacontrol.service.dns.DesecAccountManager.AccountStatus call() {
                                        return manager.getAccountStatus(desecCred.getApiToken());
                                    }
                                };

                        task.setOnSucceeded(e -> {
                            com.agency.mtacontrol.service.dns.DesecAccountManager.AccountStatus status = task.getValue();
                            Platform.runLater(() -> {
                                row.email = status.email != null ? status.email : "-";
                                row.domain = status.currentDomain != null ? status.currentDomain : "(no domain)";
                                row.status = status.valid ? "Active" : "Error";
                                row.accountStatus = status;
                                accountsTable.refresh();

                                // Update status card for first/selected account
                                if (accountsTable.getItems().indexOf(row) == 0 ||
                                        accountsTable.getSelectionModel().getSelectedItem() == row) {
                                    if (status.valid) {
                                        statusLabel.setText("Account: " + status.email + " | Domains: " + status.domainCount + "/" + status.limitDomains);
                                        domainLabel.setText(status.currentDomain != null ? "Current domain: " + status.currentDomain : "No domain configured");
                                    } else {
                                        statusLabel.setText("Error: " + status.error);
                                        domainLabel.setText("");
                                    }
                                }
                            });
                        });

                        row.email = "Loading...";
                        row.domain = "Loading...";
                        row.status = "Checking...";
                        accountsTable.getItems().add(row);

                        backgroundExecutor.submit(task);
                    }
                }

                if (accountsTable.getItems().isEmpty()) {
                    statusLabel.setText("No DeSec account configured");
                    domainLabel.setText("");
                }
            }
        };

        // Initial load
        Platform.runLater(refreshAccounts);

        // Refresh button
        refreshStatusBtn.setOnAction(e -> refreshAccounts.run());

        // Add account button
        PermissionGuard.guard(addAccountBtn, Permission.CREDENTIALS_MANAGE, "add DeSec accounts",
                () -> showAddDesecAccountDialog(refreshAccounts));

        // Edit account button
        PermissionGuard.guard(editAccountBtn, Permission.CREDENTIALS_MANAGE, "edit DeSec accounts", () -> {
            DesecAccountRow selected = accountsTable.getSelectionModel().getSelectedItem();
            if (selected != null && selected.credentials != null) {
                showEditDesecAccountDialog(selected.credentials, refreshAccounts);
            }
        });

        // Change domain button
        PermissionGuard.guard(changeDomainBtn, Permission.CREDENTIALS_MANAGE, "change DeSec domain", () -> {
            DesecAccountRow selected = accountsTable.getSelectionModel().getSelectedItem();
            if (selected != null && selected.credentials != null) {
                showChangeDomainDialog(selected.credentials, refreshAccounts);
            }
        });

        // Remove account button
        PermissionGuard.guard(removeAccountBtn, Permission.CREDENTIALS_MANAGE, "remove DeSec accounts", () -> {
            DesecAccountRow selected = accountsTable.getSelectionModel().getSelectedItem();
            if (selected != null && selected.credentials != null) {
                if (ConfirmationDialog.showDeleteConfirmation("DeSec account: " + selected.name)) {
                    com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
                    if (vault != null) {
                        vault.removeCredential(selected.credentials);
                        try {
                            vaultService.saveCurrentVaultAsync();
                            refreshAccounts.run();
                        } catch (Exception ex) {
                            showError("Failed to save vault: " + ex.getMessage());
                        }
                    }
                }
            }
        });

        VBox.setVgrow(accountsTable, Priority.ALWAYS);

        pane.getChildren().addAll(desc, statusCard, actionBar, accountsTable);

        return pane;
    }

    /**
     * Show dialog to add a new DeSec account.
     */
    private void showAddDesecAccountDialog(Runnable onComplete) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Add DeSec Account");
        dialog.setHeaderText("Enter your DeSec API token to add an account");
        dialog.initOwner(contentArea.getScene().getWindow());
        dialog.setResizable(true);

        // Set dialog pane size
        dialog.getDialogPane().setPrefWidth(500);
        dialog.getDialogPane().setPrefHeight(400);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));
        content.setPrefWidth(460);

        // Account name
        HBox nameBox = new HBox(12);
        nameBox.setAlignment(Pos.CENTER_LEFT);
        Label nameLabel = new Label("Account Name:");
        nameLabel.setMinWidth(100);
        TextField nameField = new TextField();
        nameField.setPromptText("e.g., My DeSec Account");
        nameField.setPrefWidth(280);
        HBox.setHgrow(nameField, Priority.ALWAYS);
        nameBox.getChildren().addAll(nameLabel, nameField);

        // API Token
        HBox tokenBox = new HBox(12);
        tokenBox.setAlignment(Pos.CENTER_LEFT);
        Label tokenLabel = new Label("API Token:");
        tokenLabel.setMinWidth(100);
        PasswordField tokenField = new PasswordField();
        tokenField.setPromptText("Paste your DeSec API token");
        tokenField.setPrefWidth(280);
        HBox.setHgrow(tokenField, Priority.ALWAYS);
        tokenBox.getChildren().addAll(tokenLabel, tokenField);

        // Token help
        Label tokenHelp = new Label("Get your API token from: https://desec.io/tokens");
        tokenHelp.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + AppTheme.PRIMARY + "; -fx-cursor: hand;");
        tokenHelp.setOnMouseClicked(e -> {
            try {
                java.awt.Desktop.getDesktop().browse(new java.net.URI("https://desec.io/tokens"));
            } catch (Exception ex) {
                log.warn("Could not open browser: {}", ex.getMessage());
            }
        });

        // Domain name (optional - for new domain)
        HBox domainBox = new HBox(12);
        domainBox.setAlignment(Pos.CENTER_LEFT);
        Label domainLabel = new Label("Domain:");
        domainLabel.setMinWidth(100);
        TextField domainField = new TextField();
        domainField.setPromptText("e.g., mydomain (optional, .dedyn.io added)");
        domainField.setPrefWidth(280);
        HBox.setHgrow(domainField, Priority.ALWAYS);
        domainBox.getChildren().addAll(domainLabel, domainField);

        Label domainHelp = new Label("Leave empty to use existing domain, or enter new domain name to create");
        domainHelp.getStyleClass().add("label-helper");
        domainHelp.setWrapText(true);

        // Validation status
        Label validationLabel = new Label("");
        validationLabel.setWrapText(true);
        validationLabel.setStyle("-fx-padding: 8; -fx-background-radius: 4;");
        validationLabel.setVisible(false);
        validationLabel.setManaged(false);

        // Validate button
        Button validateBtn = new Button("Validate Token");
        validateBtn.getStyleClass().add("button");

        content.getChildren().addAll(nameBox, tokenBox, tokenHelp, domainBox, domainHelp, validateBtn, validationLabel);

        // Add buttons first so they're available
        ButtonType addBtn = new ButtonType("Add Account", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(addBtn, cancelBtn);

        // Set content after buttons
        dialog.getDialogPane().setContent(content);

        Node addButton = dialog.getDialogPane().lookupButton(addBtn);
        addButton.setDisable(true);
        addButton.getStyleClass().add("primary-button");

        // Store validation result
        final com.agency.mtacontrol.service.dns.DesecAccountManager.AccountValidationResult[] validationResult = {null};

        validateBtn.setOnAction(e -> {
            String token = tokenField.getText().trim();
            if (token.isEmpty()) {
                validationLabel.setText("Please enter an API token");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(validationLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                validationLabel.setVisible(true);
                validationLabel.setManaged(true);
                return;
            }

            validateBtn.setDisable(true);
            validateBtn.setText("Validating...");

            javafx.concurrent.Task<com.agency.mtacontrol.service.dns.DesecAccountManager.AccountValidationResult> task =
                    new javafx.concurrent.Task<>() {
                        @Override
                        protected com.agency.mtacontrol.service.dns.DesecAccountManager.AccountValidationResult call() {
                            com.agency.mtacontrol.service.dns.DesecAccountManager manager =
                                    new com.agency.mtacontrol.service.dns.DesecAccountManager();
                            return manager.validateToken(token);
                        }
                    };

            task.setOnSucceeded(ev -> {
                validationResult[0] = task.getValue();
                Platform.runLater(() -> {
                    validateBtn.setDisable(false);
                    validateBtn.setText("Validate Token");
                    validationLabel.setVisible(true);
                    validationLabel.setManaged(true);

                    if (validationResult[0].valid) {
                        validationLabel.setText("✓ " + validationResult[0].message);
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(validationLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.SUCCESS);
                        addButton.setDisable(false);

                        // Auto-fill name if empty
                        if (nameField.getText().trim().isEmpty() && validationResult[0].accountInfo != null) {
                            nameField.setText("DeSec - " + validationResult[0].accountInfo.email);
                        }

                        // Show existing domain if any
                        if (!validationResult[0].existingDomains.isEmpty()) {
                            String existingDomain = validationResult[0].existingDomains.get(0).name;
                            domainField.setPromptText("Existing: " + existingDomain);
                        }
                    } else {
                        validationLabel.setText("✗ " + validationResult[0].message);
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(validationLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                        addButton.setDisable(true);
                    }
                });
            });

            task.setOnFailed(ev -> {
                Platform.runLater(() -> {
                    validateBtn.setDisable(false);
                    validateBtn.setText("Validate Token");
                    validationLabel.setText("✗ Validation failed: " + task.getException().getMessage());
                    com.agency.mtacontrol.ui.theme.StyleUtils.applyStatusLabel(validationLabel, com.agency.mtacontrol.ui.theme.StyleUtils.StatusLabelType.DANGER);
                    validationLabel.setVisible(true);
                    validationLabel.setManaged(true);
                });
            });

            backgroundExecutor.submit(task);
        });

        dialog.setResultConverter(buttonType -> {
            if (buttonType == addBtn && validationResult[0] != null && validationResult[0].valid) {
                String name = nameField.getText().trim();
                String token = tokenField.getText().trim();
                String domain = domainField.getText().trim();

                // Create and save credentials
                com.agency.mtacontrol.model.Credentials.DesecCredentials creds =
                        new com.agency.mtacontrol.model.Credentials.DesecCredentials();
                creds.setLabel(name.isEmpty() ? "DeSec Account" : name);
                creds.setApiToken(token);

                // Handle domain
                if (!domain.isEmpty()) {
                    // User wants a specific domain - may need to switch
                    handleDomainSetup(token, domain, creds, onComplete);
                } else if (!validationResult[0].existingDomains.isEmpty()) {
                    // Use existing domain
                    String existingDomain = validationResult[0].existingDomains.get(0).name;
                    creds.setDomain(existingDomain.replace(".dedyn.io", ""));
                    saveDesecCredentials(creds, onComplete);
                } else {
                    // No domain - just save credentials
                    saveDesecCredentials(creds, onComplete);
                }
            }
            return null;
        });

        dialog.showAndWait();
    }

    /**
     * Handle domain setup - create new or switch from existing.
     */
    private void handleDomainSetup(String token, String domain,
                                   com.agency.mtacontrol.model.Credentials.DesecCredentials creds,
                                   Runnable onComplete) {
        com.agency.mtacontrol.service.dns.DesecAccountManager manager =
                new com.agency.mtacontrol.service.dns.DesecAccountManager();

        // Show progress dialog
        Dialog<Void> progressDialog = new Dialog<>();
        progressDialog.setTitle("Setting Up Domain");
        progressDialog.setHeaderText("Configuring domain: " + domain);
        progressDialog.initOwner(contentArea.getScene().getWindow());

        VBox progressContent = new VBox(12);
        progressContent.setPadding(new Insets(16));
        progressContent.setPrefWidth(400);

        ProgressIndicator progress = new ProgressIndicator();
        progress.setPrefSize(50, 50);

        Label statusLabel = new Label("Checking domain...");
        statusLabel.setWrapText(true);

        progressContent.getChildren().addAll(progress, statusLabel);
        progressContent.setAlignment(Pos.CENTER);
        progressDialog.getDialogPane().setContent(progressContent);

        ButtonType closeBtn = new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);
        progressDialog.getDialogPane().getButtonTypes().add(closeBtn);
        progressDialog.getDialogPane().lookupButton(closeBtn).setDisable(true);

        progressDialog.show();

        javafx.concurrent.Task<com.agency.mtacontrol.service.dns.DesecAccountManager.DomainSwitchResult> task =
                new javafx.concurrent.Task<>() {
                    @Override
                    protected com.agency.mtacontrol.service.dns.DesecAccountManager.DomainSwitchResult call() throws Exception {
                        return manager.switchDomain(token, domain);
                    }
                };

        task.setOnSucceeded(e -> {
            com.agency.mtacontrol.service.dns.DesecAccountManager.DomainSwitchResult result = task.getValue();
            Platform.runLater(() -> {
                progressDialog.getDialogPane().lookupButton(closeBtn).setDisable(false);
                progress.setProgress(1.0);

                if (result.success) {
                    statusLabel.setText("✓ " + result.message);
                    com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.SUCCESS_DARK);

                    // Update credentials with domain
                    String finalDomain = result.newDomain != null ? result.newDomain.name : domain;
                    creds.setDomain(finalDomain.replace(".dedyn.io", ""));
                    saveDesecCredentials(creds, onComplete);
                } else {
                    statusLabel.setText("✗ " + result.error);
                    com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.DANGER);
                }
            });
        });

        task.setOnFailed(e -> {
            Platform.runLater(() -> {
                progressDialog.getDialogPane().lookupButton(closeBtn).setDisable(false);
                statusLabel.setText("✗ Error: " + task.getException().getMessage());
                com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.DANGER);
            });
        });

        backgroundExecutor.submit(task);
    }

    /**
     * Save DeSec credentials to vault.
     */
    private void saveDesecCredentials(com.agency.mtacontrol.model.Credentials.DesecCredentials creds, Runnable onComplete) {
        try {
            com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
            if (vault != null) {
                vault.addCredential(creds);
                vaultService.saveCurrentVaultAsync();

                if (onComplete != null) {
                    Platform.runLater(onComplete);
                }
            }
        } catch (Exception e) {
            log.error("Failed to save credentials: {}", e.getMessage());
            showError("Failed to save credentials: " + e.getMessage());
        }
    }

    /**
     * Show dialog to change domain for an account.
     */
    private void showChangeDomainDialog(com.agency.mtacontrol.model.Credentials.DesecCredentials credentials,
                                        Runnable onComplete) {
        Dialog<String> dialog = new Dialog<>();
        dialog.setTitle("Change Domain");
        dialog.setHeaderText("Change domain for account: " + credentials.getLabel());
        dialog.initOwner(contentArea.getScene().getWindow());

        VBox content = new VBox(16);
        content.setPadding(new Insets(16));
        content.setPrefWidth(400);

        Label currentLabel = new Label("Current domain: " +
                (credentials.getDomain() != null ? credentials.getDomain() + ".dedyn.io" : "None"));
        currentLabel.getStyleClass().add("text-neutral-dark");

        HBox domainBox = new HBox(12);
        domainBox.setAlignment(Pos.CENTER_LEFT);
        Label domainLabel = new Label("New Domain:");
        domainLabel.setMinWidth(100);
        TextField domainField = new TextField();
        domainField.setPromptText("e.g., mynewdomain");
        HBox.setHgrow(domainField, Priority.ALWAYS);
        domainBox.getChildren().addAll(domainLabel, domainField);

        Label warningLabel = new Label("⚠ Warning: Changing domain will DELETE the old domain and all its DNS records!");
        warningLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");
        warningLabel.setWrapText(true);

        content.getChildren().addAll(currentLabel, domainBox, warningLabel);

        dialog.getDialogPane().setContent(content);

        ButtonType changeBtn = new ButtonType("Change Domain", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(changeBtn, cancelBtn);

        dialog.getDialogPane().lookupButton(changeBtn)
                .setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-text-fill: white;");

        dialog.setResultConverter(buttonType -> {
            if (buttonType == changeBtn) {
                return domainField.getText().trim();
            }
            return null;
        });

        dialog.showAndWait().ifPresent(newDomain -> {
            if (!newDomain.isEmpty()) {
                handleDomainSetup(credentials.getApiToken(), newDomain, credentials, () -> {
                    try {
                        vaultService.saveCurrentVaultAsync();
                        if (onComplete != null) {
                            onComplete.run();
                        }
                    } catch (Exception e) {
                        showError("Failed to save: " + e.getMessage());
                    }
                });
            }
        });
    }

    /**
     * Show dialog to edit an existing DeSec account (name and token).
     */
    private void showEditDesecAccountDialog(com.agency.mtacontrol.model.Credentials.DesecCredentials cred, Runnable onComplete) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Edit DeSec Account");
        dialog.setHeaderText("Update DeSec account credentials");
        dialog.initOwner(contentArea.getScene().getWindow());
        dialog.setResizable(true);
        dialog.getDialogPane().setPrefWidth(500);
        dialog.getDialogPane().setPrefHeight(300);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        HBox nameBox = new HBox(12);
        nameBox.setAlignment(Pos.CENTER_LEFT);
        Label nameLabel = new Label("Account Name:");
        nameLabel.setMinWidth(100);
        TextField nameField = new TextField(cred.getLabel() != null ? cred.getLabel() : "");
        HBox.setHgrow(nameField, Priority.ALWAYS);
        nameBox.getChildren().addAll(nameLabel, nameField);

        HBox tokenBox = new HBox(12);
        tokenBox.setAlignment(Pos.CENTER_LEFT);
        Label tokenLabel = new Label("API Token:");
        tokenLabel.setMinWidth(100);
        PasswordField tokenField = new PasswordField();
        tokenField.setText(cred.getApiToken() != null ? cred.getApiToken() : "");
        HBox.setHgrow(tokenField, Priority.ALWAYS);
        tokenBox.getChildren().addAll(tokenLabel, tokenField);

        Label domainInfo = new Label("Current domain: " +
                (cred.getDomain() != null ? cred.getDomain() + ".dedyn.io" : "None") +
                "  (use 'Change Domain' button to modify)");
        domainInfo.getStyleClass().add("label-helper");
        domainInfo.setWrapText(true);

        content.getChildren().addAll(nameBox, tokenBox, domainInfo);

        ButtonType saveBtn = new ButtonType("Save Changes", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtn, cancelBtn);
        dialog.getDialogPane().setContent(content);

        Node saveBtnNode = dialog.getDialogPane().lookupButton(saveBtn);
        saveBtnNode.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String token = tokenField.getText().trim();
            if (token.isEmpty()) {
                DialogUtils.showError("Validation Error", "Missing Required Field", "API Token is required.");
                event.consume();
                return;
            }
            cred.setLabel(nameField.getText().trim().isEmpty() ? "DeSec Account" : nameField.getText().trim());
            cred.setApiToken(token);
            try {
                updateCredentialInVault(onComplete);
                DialogUtils.showSuccess("Account Updated", "DeSec Account Updated",
                        "\"" + cred.getLabel() + "\" has been updated successfully.");
            } catch (Exception ex) {
                DialogUtils.showError("Save Failed", "Could not update account",
                            ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
                event.consume();
            }
        });

        dialog.showAndWait();
    }

    /**
     * Show error dialog.
     */
    private void showError(String message) {
        Platform.runLater(() -> {
            DialogUtils.showError("Error", "An error occurred", message);
        });
    }

    /**
     * Helper class for DeSec accounts table.
     */
    private static class DesecAccountRow {
        String name;
        String email;
        String domain;
        String status;
        com.agency.mtacontrol.model.Credentials.DesecCredentials credentials;
        com.agency.mtacontrol.service.dns.DesecAccountManager.AccountStatus accountStatus;
    }

    private Pane buildBulkOpsView() {
        VBox view = new VBox(16);

        Label title = new Label("Bulk Operations");
        title.getStyleClass().add("page-title");

        Label subtitle = new Label("Execute operations across multiple servers and IPs");
        subtitle.getStyleClass().add("page-subtitle");

        // Task groups card
        VBox taskGroupsCard = new VBox(0);
        taskGroupsCard.getStyleClass().add("card");

        HBox tgHeader = new HBox();
        tgHeader.getStyleClass().add("card-header");
        Label tgTitle = new Label("Task Groups");
        tgTitle.getStyleClass().add("card-title");
        tgHeader.getChildren().add(tgTitle);

        VBox tgContent = new VBox(12);
        tgContent.getStyleClass().add("card-content");

        tgContent.getChildren().addAll(
                buildTaskGroupItem("NEXT_Servers", "ABS1-4", "oversystematicalnessa.dedyn.io"),
                buildTaskGroupItem("GRIT_Servers", "BBS1-4", "jackoversystematicalnessa.dedyn.io"),
                buildTaskGroupItem("REST_Servers", "CBS1-3", "neloversystematicalnessa.dedyn.io")
        );

        taskGroupsCard.getChildren().addAll(tgHeader, tgContent);

        // Operations card
        VBox opsCard = new VBox(0);
        opsCard.getStyleClass().add("card");

        HBox opsHeader = new HBox();
        opsHeader.getStyleClass().add("card-header");
        Label opsTitle = new Label("Available Operations");
        opsTitle.getStyleClass().add("card-title");
        opsHeader.getChildren().add(opsTitle);

        VBox opsContent = new VBox(12);
        opsContent.getStyleClass().add("card-content");

        Button ipRenewalBtn = new Button("IP Renewal (Full Cycle)");
        ipRenewalBtn.getStyleClass().addAll("button", "button-orange");
        ipRenewalBtn.setPrefWidth(250);

        Button allocateIpsBtn = new Button("Allocate New IPs");
        allocateIpsBtn.getStyleClass().addAll("button", "button-primary");
        allocateIpsBtn.setPrefWidth(250);

        Button updateDnsBtn = new Button("Update DNS Records");
        updateDnsBtn.getStyleClass().addAll("button", "button-primary");
        updateDnsBtn.setPrefWidth(250);

        Button configRdnsBtn = new Button("Configure Reverse DNS");
        configRdnsBtn.getStyleClass().addAll("button", "button-primary");
        configRdnsBtn.setPrefWidth(250);

        opsContent.getChildren().addAll(ipRenewalBtn, allocateIpsBtn, updateDnsBtn, configRdnsBtn);
        opsCard.getChildren().addAll(opsHeader, opsContent);

        // IP Management Operations card
        VBox ipMgmtCard = new VBox(0);
        ipMgmtCard.getStyleClass().add("card");

        HBox ipMgmtHeader = new HBox();
        ipMgmtHeader.getStyleClass().add("card-header");
        Label ipMgmtTitle = new Label("IP Management Tools");
        ipMgmtTitle.getStyleClass().add("card-title");
        ipMgmtHeader.getChildren().add(ipMgmtTitle);

        VBox ipMgmtContent = new VBox(12);
        ipMgmtContent.getStyleClass().add("card-content");

        // Bulk IP Management button
        Button bulkIpMgmtBtn = new Button("Bulk IP Management");
        bulkIpMgmtBtn.getStyleClass().addAll("button", "button-primary");
        bulkIpMgmtBtn.setPrefWidth(250);
        FontIcon bulkIcon = new FontIcon(FontAwesomeSolid.TASKS);
        bulkIcon.setIconSize(14);
        bulkIpMgmtBtn.setGraphic(bulkIcon);
        bulkIpMgmtBtn.setOnAction(e -> showBulkIPManagement());

        // IP Cleanup button
        Button ipCleanupBtn = new Button("IP Cleanup");
        ipCleanupBtn.getStyleClass().addAll("button", "button-warning");
        ipCleanupBtn.setPrefWidth(250);
        FontIcon cleanupIcon = new FontIcon(FontAwesomeSolid.TRASH_ALT);
        cleanupIcon.setIconSize(14);
        ipCleanupBtn.setGraphic(cleanupIcon);
        ipCleanupBtn.setOnAction(e -> showIPCleanup());

        // Instance IP Migration button
        Button ipMigrationBtn = new Button("Instance IP Migration");
        ipMigrationBtn.getStyleClass().addAll("button", "button-primary");
        ipMigrationBtn.setPrefWidth(250);
        FontIcon migrationIcon = new FontIcon(FontAwesomeSolid.EXCHANGE_ALT);
        migrationIcon.setIconSize(14);
        ipMigrationBtn.setGraphic(migrationIcon);
        ipMigrationBtn.setOnAction(e -> showInstanceIPMigration());

        // PTR Management button
        Button ptrMgmtBtn = new Button("PTR Management");
        ptrMgmtBtn.getStyleClass().addAll("button", "button-primary");
        ptrMgmtBtn.setPrefWidth(250);
        FontIcon ptrIcon = new FontIcon(FontAwesomeSolid.NETWORK_WIRED);
        ptrIcon.setIconSize(14);
        ptrMgmtBtn.setGraphic(ptrIcon);
        ptrMgmtBtn.setOnAction(e -> showPTRManagement());

        // Bulk Instance Management button
        Button bulkInstanceMgmtBtn = new Button("Bulk Instance Management");
        bulkInstanceMgmtBtn.getStyleClass().addAll("button", "button-primary");
        bulkInstanceMgmtBtn.setPrefWidth(250);
        FontIcon instanceIcon = new FontIcon(FontAwesomeSolid.SERVER);
        instanceIcon.setIconSize(14);
        bulkInstanceMgmtBtn.setGraphic(instanceIcon);
        bulkInstanceMgmtBtn.setOnAction(e -> showBulkInstanceManagement());

        // Secondary IP Renewal button
        Button secondaryIpRenewalBtn = new Button("Secondary IP Renewal");
        secondaryIpRenewalBtn.getStyleClass().addAll("button", "button-primary");
        secondaryIpRenewalBtn.setPrefWidth(250);
        FontIcon renewalIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        renewalIcon.setIconSize(14);
        secondaryIpRenewalBtn.setGraphic(renewalIcon);
        secondaryIpRenewalBtn.setOnAction(e -> showSecondaryIPRenewal());

        // SPF & DMARC Management button
        Button spfDmarcBulkBtn = new Button("SPF & DMARC Records");
        spfDmarcBulkBtn.getStyleClass().addAll("button", "button-success");
        spfDmarcBulkBtn.setPrefWidth(250);
        FontIcon spfDmarcIcon = new FontIcon(FontAwesomeSolid.SHIELD_ALT);
        spfDmarcIcon.setIconSize(14);
        spfDmarcBulkBtn.setGraphic(spfDmarcIcon);
        spfDmarcBulkBtn.setOnAction(e -> showBulkSpfDmarcDialog());

        ipMgmtContent.getChildren().addAll(bulkIpMgmtBtn, ipCleanupBtn, ipMigrationBtn, ptrMgmtBtn, bulkInstanceMgmtBtn, secondaryIpRenewalBtn, spfDmarcBulkBtn);
        ipMgmtCard.getChildren().addAll(ipMgmtHeader, ipMgmtContent);

        HBox cardsRow = new HBox(16, taskGroupsCard, opsCard);
        HBox.setHgrow(taskGroupsCard, Priority.ALWAYS);

        view.getChildren().addAll(title, subtitle, cardsRow, ipMgmtCard);
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(60, title, subtitle, cardsRow, ipMgmtCard).play();

        return view;
    }

    private HBox buildTaskGroupItem(String name, String servers, String domain) {
        HBox item = new HBox(12);
        item.setAlignment(Pos.CENTER_LEFT);
        item.setStyle("-fx-padding: 8px; -fx-background-color: " + AppTheme.bgPrimary() + "; -fx-background-radius: 4px;");

        CheckBox check = new CheckBox();

        VBox info = new VBox(2);
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("font-bold");

        Label serversLabel = new Label("Servers: " + servers);
        serversLabel.getStyleClass().add("label-caption");

        Label domainLabel = new Label("Domain: " + domain);
        domainLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.PRIMARY + ";");

        info.getChildren().addAll(nameLabel, serversLabel, domainLabel);

        item.getChildren().addAll(check, info);

        return item;
    }

    private Pane buildSettingsView() {
        ScrollPane scrollPane = new ScrollPane();
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.getStyleClass().add("scroll-pane-transparent");

        VBox view = new VBox(20);
        view.setPadding(new Insets(0, 0, 20, 0));

        // Page header
        Label title = new Label("Settings (Admin Only)");
        title.getStyleClass().add("page-title");
        Label subtitle = new Label("Configure AWS IAM, DNS providers, and system settings");
        subtitle.getStyleClass().add("page-subtitle");
        VBox header = new VBox(4, title, subtitle);
        header.getStyleClass().add("page-header");

        // ===== Cloud Accounts Card (Multi-Account) =====
        VBox awsCard = buildCloudAccountsCard();

        // ===== DNS Providers Card =====
        VBox dnsCard = buildSettingsCard("DNS Providers", FontAwesomeSolid.GLOBE, AppTheme.SUCCESS);

        VBox dnsRows = new VBox(0);
        dnsRows.getChildren().addAll(
            buildDnsProviderRow("Cloudflare", FontAwesomeSolid.CLOUD, "#F48120",
                DnsCredentialsDialog.DnsProvider.CLOUDFLARE),
            buildDnsProviderRow("DeSec", FontAwesomeSolid.SHIELD_ALT, "#0052CC",
                DnsCredentialsDialog.DnsProvider.DESEC),
            buildDnsProviderRow("Namecheap", FontAwesomeSolid.GLOBE, "#DE5833",
                DnsCredentialsDialog.DnsProvider.NAMECHEAP),
            buildDnsProviderRow("GoDaddy", FontAwesomeSolid.SERVER, "#1BDBDB",
                DnsCredentialsDialog.DnsProvider.GODADDY)
        );

        dnsCard.getChildren().add(dnsRows);

        // ===== Security Card =====
        VBox secCard = buildSettingsCard("Security", FontAwesomeSolid.LOCK, AppTheme.WARNING_DARK);

        VBox secRows = new VBox(0);

        // Change password row
        HBox passRow = new HBox(12);
        passRow.getStyleClass().add("settings-provider-row");
        passRow.setAlignment(Pos.CENTER_LEFT);

        StackPane passIconBox = buildSettingsIconBox(FontAwesomeSolid.KEY, AppTheme.NEUTRAL);
        VBox passInfo = new VBox(2);
        Label passName = new Label("My Password");
        passName.getStyleClass().add("label-section-header");
        Label passDesc = new Label("Change your login password");
        passDesc.getStyleClass().add("label-caption");
        passInfo.getChildren().addAll(passName, passDesc);
        HBox.setHgrow(passInfo, Priority.ALWAYS);

        Button changePassBtn = new Button("Change");
        changePassBtn.getStyleClass().addAll("button", "button-primary");
        changePassBtn.setOnAction(e -> showChangePasswordDialog());
        passRow.getChildren().addAll(passIconBox, passInfo, changePassBtn);

        // Auto-lock row
        HBox lockRow = new HBox(12);
        lockRow.getStyleClass().add("settings-provider-row");
        lockRow.setAlignment(Pos.CENTER_LEFT);

        StackPane lockIconBox = buildSettingsIconBox(FontAwesomeSolid.CLOCK, AppTheme.NEUTRAL);
        VBox lockInfo = new VBox(2);
        Label lockName = new Label("Auto-Lock Timeout");
        lockName.getStyleClass().add("label-section-header");
        Label lockDesc = new Label("Automatically lock the vault after inactivity");
        lockDesc.getStyleClass().add("label-caption");
        lockInfo.getChildren().addAll(lockName, lockDesc);
        HBox.setHgrow(lockInfo, Priority.ALWAYS);

        ComboBox<String> autoLockCombo = new ComboBox<>();
        autoLockCombo.getItems().addAll("15 minutes", "30 minutes", "1 hour", "2 hours", "4 hours", "8 hours", "Never");
        autoLockCombo.setPrefWidth(130);
        try {
            var vault = vaultService.getCurrentVault();
            if (vault != null && vault.getSettings() != null) {
                autoLockCombo.setValue(formatAutoLockMinutes(vault.getSettings().getAutoLockMinutes()));
            } else {
                autoLockCombo.setValue("8 hours");
            }
        } catch (Exception e) {
            autoLockCombo.setValue("8 hours");
        }
        autoLockCombo.setOnAction(e -> {
            int minutes = parseAutoLockMinutes(autoLockCombo.getValue());
            try {
                var vault = vaultService.getCurrentVault();
                if (vault != null && vault.getSettings() != null) {
                    vault.getSettings().setAutoLockMinutes(minutes);
                    vaultService.saveCurrentVaultAsync();
                    ToastNotification.success("Auto-lock timeout updated");
                }
            } catch (Exception ex) {
                log.error("Failed to save auto-lock setting", ex);
                ToastNotification.error("Failed to save setting");
            }
        });
        lockRow.getChildren().addAll(lockIconBox, lockInfo, autoLockCombo);

        secRows.getChildren().addAll(passRow, lockRow);
        secCard.getChildren().add(secRows);

        // ===== Application Card =====
        VBox appCard = buildSettingsCard("Application", FontAwesomeSolid.COG, AppTheme.ACCENT);

        VBox appRows = new VBox(0);

        // Theme toggle row
        HBox themeRow = new HBox(12);
        themeRow.getStyleClass().add("settings-provider-row");
        themeRow.setAlignment(Pos.CENTER_LEFT);

        StackPane themeIconBox = buildSettingsIconBox(FontAwesomeSolid.ADJUST, AppTheme.ACCENT);
        VBox themeInfo = new VBox(2);
        Label themeName = new Label("Dark Mode");
        themeName.getStyleClass().add("label-section-header");
        Label themeDesc = new Label("Toggle between light and dark theme (Ctrl+D)");
        themeDesc.getStyleClass().add("label-caption");
        themeInfo.getChildren().addAll(themeName, themeDesc);
        HBox.setHgrow(themeInfo, Priority.ALWAYS);

        ThemeManager themeManager = ThemeManager.getInstance();
        javafx.scene.control.ToggleButton darkModeToggle = new javafx.scene.control.ToggleButton();
        darkModeToggle.setSelected(themeManager.isDarkMode());
        darkModeToggle.setText(themeManager.isDarkMode() ? "ON" : "OFF");
        darkModeToggle.setPrefWidth(60);
        darkModeToggle.getStyleClass().addAll("button", "button-toolbar");
        if (themeManager.isDarkMode()) darkModeToggle.getStyleClass().add("button-primary");
        darkModeToggle.setOnAction(e -> {
            themeManager.toggleDarkMode();
            darkModeToggle.setText(themeManager.isDarkMode() ? "ON" : "OFF");
            if (themeManager.isDarkMode()) {
                darkModeToggle.getStyleClass().add("button-primary");
            } else {
                darkModeToggle.getStyleClass().remove("button-primary");
            }
        });
        themeRow.getChildren().addAll(themeIconBox, themeInfo, darkModeToggle);

        // Density mode row
        HBox densityRow = new HBox(12);
        densityRow.getStyleClass().add("settings-provider-row");
        densityRow.setAlignment(Pos.CENTER_LEFT);

        StackPane densityIconBox = buildSettingsIconBox(FontAwesomeSolid.COMPRESS_ARROWS_ALT, AppTheme.PRIMARY);
        VBox densityInfo = new VBox(2);
        Label densityName = new Label("Display Density");
        densityName.getStyleClass().add("label-section-header");
        Label densityDesc = new Label("Adjust spacing for tables, buttons, and inputs");
        densityDesc.getStyleClass().add("label-caption");
        densityInfo.getChildren().addAll(densityName, densityDesc);
        HBox.setHgrow(densityInfo, Priority.ALWAYS);

        ComboBox<String> densityCombo = new ComboBox<>();
        densityCombo.getItems().addAll("comfortable", "compact", "dense");
        com.agency.mtacontrol.service.UserPreferencesService prefsSvc =
                com.agency.mtacontrol.service.UserPreferencesService.getInstance();
        densityCombo.setValue(prefsSvc != null ? prefsSvc.getDensityMode() : "comfortable");
        densityCombo.setPrefWidth(140);
        densityCombo.getStyleClass().add("styled-combo");
        densityCombo.setOnAction(e -> {
            String mode = densityCombo.getValue();
            var svc = com.agency.mtacontrol.service.UserPreferencesService.getInstance();
            if (svc != null) svc.setDensityMode(mode);
            applyDensityModeToScene(mode);
        });
        densityRow.getChildren().addAll(densityIconBox, densityInfo, densityCombo);

        // High contrast accessibility row
        HBox contrastRow = new HBox(12);
        contrastRow.getStyleClass().add("settings-provider-row");
        contrastRow.setAlignment(Pos.CENTER_LEFT);

        StackPane contrastIconBox = buildSettingsIconBox(FontAwesomeSolid.ADJUST, AppTheme.WARNING);
        VBox contrastInfo = new VBox(2);
        Label contrastName = new Label("High Contrast Mode");
        contrastName.getStyleClass().add("label-section-header");
        Label contrastDesc = new Label("Boost borders, text weight, and focus indicators for accessibility");
        contrastDesc.getStyleClass().add("label-caption");
        contrastInfo.getChildren().addAll(contrastName, contrastDesc);
        HBox.setHgrow(contrastInfo, Priority.ALWAYS);

        javafx.scene.control.ToggleButton contrastToggle = new javafx.scene.control.ToggleButton();
        contrastToggle.setSelected(com.agency.mtacontrol.ui.ThemeManager.getInstance().isHighContrast());
        contrastToggle.setText(contrastToggle.isSelected() ? "ON" : "OFF");
        contrastToggle.getStyleClass().addAll("button", "toggle-button");
        contrastToggle.setOnAction(e -> {
            boolean on = contrastToggle.isSelected();
            com.agency.mtacontrol.ui.ThemeManager.getInstance().setHighContrast(on);
            contrastToggle.setText(on ? "ON" : "OFF");
        });
        contrastRow.getChildren().addAll(contrastIconBox, contrastInfo, contrastToggle);

        // Notification sounds row
        HBox soundRow = new HBox(12);
        soundRow.getStyleClass().add("settings-provider-row");
        soundRow.setAlignment(Pos.CENTER_LEFT);

        StackPane soundIconBox = buildSettingsIconBox(FontAwesomeSolid.VOLUME_UP, AppTheme.PRIMARY);
        VBox soundInfo = new VBox(2);
        Label soundName = new Label("Notification Sounds");
        soundName.getStyleClass().add("label-section-header");
        Label soundDesc = new Label("Play a short tone when success, warning, or error toasts appear");
        soundDesc.getStyleClass().add("label-caption");
        soundInfo.getChildren().addAll(soundName, soundDesc);
        HBox.setHgrow(soundInfo, Priority.ALWAYS);

        javafx.scene.control.ToggleButton soundToggle = new javafx.scene.control.ToggleButton();
        soundToggle.setSelected(com.agency.mtacontrol.service.UserPreferencesService.getInstance().isNotificationSoundsEnabled());
        soundToggle.setText(soundToggle.isSelected() ? "ON" : "OFF");
        soundToggle.getStyleClass().addAll("button", "toggle-button");
        soundToggle.setOnAction(e -> {
            boolean on = soundToggle.isSelected();
            com.agency.mtacontrol.service.UserPreferencesService.getInstance().setNotificationSoundsEnabled(on);
            soundToggle.setText(on ? "ON" : "OFF");
            if (on) {
                // Preview the sound so the user can confirm it works.
                com.agency.mtacontrol.service.NotificationSoundService.play(
                        com.agency.mtacontrol.service.NotificationSoundService.Variant.SUCCESS);
            }
        });
        soundRow.getChildren().addAll(soundIconBox, soundInfo, soundToggle);

        // Alert rules row
        HBox alertsRow = new HBox(12);
        alertsRow.getStyleClass().add("settings-provider-row");
        alertsRow.setAlignment(Pos.CENTER_LEFT);

        StackPane alertsIconBox = buildSettingsIconBox(FontAwesomeSolid.BELL, AppTheme.DANGER);
        VBox alertsInfo = new VBox(2);
        Label alertsName = new Label("Alert Rules");
        alertsName.getStyleClass().add("label-section-header");
        Label alertsDesc = new Label("Threshold rules that trigger toast notifications when metrics cross limits");
        alertsDesc.getStyleClass().add("label-caption");
        alertsInfo.getChildren().addAll(alertsName, alertsDesc);
        HBox.setHgrow(alertsInfo, Priority.ALWAYS);

        Button manageAlertsBtn = new Button("Manage");
        FontIcon manageIcon = new FontIcon(FontAwesomeSolid.COG);
        manageIcon.setIconSize(12);
        manageAlertsBtn.setGraphic(manageIcon);
        manageAlertsBtn.getStyleClass().addAll("button", "button-primary");
        manageAlertsBtn.setOnAction(e -> {
            com.agency.mtacontrol.ui.components.AlertRulesDialog dlg =
                    new com.agency.mtacontrol.ui.components.AlertRulesDialog(
                            contentArea.getScene() != null ? contentArea.getScene().getWindow() : null);
            dlg.showAndWait();
        });
        alertsRow.getChildren().addAll(alertsIconBox, alertsInfo, manageAlertsBtn);

        // Scheduled operations row
        HBox schedRow = new HBox(12);
        schedRow.getStyleClass().add("settings-provider-row");
        schedRow.setAlignment(Pos.CENTER_LEFT);

        StackPane schedIconBox = buildSettingsIconBox(FontAwesomeSolid.CLOCK, AppTheme.PRIMARY);
        VBox schedInfo = new VBox(2);
        Label schedName = new Label("Scheduled Operations");
        schedName.getStyleClass().add("label-section-header");
        Label schedDesc = new Label("Recurring tasks that run at fixed intervals or specific times");
        schedDesc.getStyleClass().add("label-caption");
        schedInfo.getChildren().addAll(schedName, schedDesc);
        HBox.setHgrow(schedInfo, Priority.ALWAYS);

        Button manageSchedBtn = new Button("Manage");
        FontIcon schedManageIcon = new FontIcon(FontAwesomeSolid.COG);
        schedManageIcon.setIconSize(12);
        manageSchedBtn.setGraphic(schedManageIcon);
        manageSchedBtn.getStyleClass().addAll("button", "button-primary");
        manageSchedBtn.setOnAction(e -> {
            com.agency.mtacontrol.ui.components.ScheduledOperationsDialog dlg =
                    new com.agency.mtacontrol.ui.components.ScheduledOperationsDialog(
                            contentArea.getScene() != null ? contentArea.getScene().getWindow() : null);
            dlg.showAndWait();
        });
        schedRow.getChildren().addAll(schedIconBox, schedInfo, manageSchedBtn);

        // Export reports row
        HBox reportRow = new HBox(12);
        reportRow.getStyleClass().add("settings-provider-row");
        reportRow.setAlignment(Pos.CENTER_LEFT);

        StackPane reportIconBox = buildSettingsIconBox(FontAwesomeSolid.FILE_EXPORT, AppTheme.SUCCESS);
        VBox reportInfo = new VBox(2);
        Label reportName = new Label("Export Report");
        reportName.getStyleClass().add("label-section-header");
        Label reportDesc = new Label("Generate a shareable HTML report of infrastructure state, IPs and recent operations");
        reportDesc.getStyleClass().add("label-caption");
        reportInfo.getChildren().addAll(reportName, reportDesc);
        HBox.setHgrow(reportInfo, Priority.ALWAYS);

        Button exportInfraBtn = new Button("Infrastructure");
        FontIcon exportInfraIcon = new FontIcon(FontAwesomeSolid.DOWNLOAD);
        exportInfraIcon.setIconSize(12);
        exportInfraBtn.setGraphic(exportInfraIcon);
        exportInfraBtn.getStyleClass().addAll("button");
        exportInfraBtn.setOnAction(e -> exportInfrastructureReport());

        Button exportAuditBtn = new Button("Audit");
        FontIcon exportAuditIcon = new FontIcon(FontAwesomeSolid.DOWNLOAD);
        exportAuditIcon.setIconSize(12);
        exportAuditBtn.setGraphic(exportAuditIcon);
        exportAuditBtn.getStyleClass().addAll("button", "button-primary");
        exportAuditBtn.setOnAction(e -> exportAuditReport());

        reportRow.getChildren().addAll(reportIconBox, reportInfo, exportInfraBtn, exportAuditBtn);

        // Keyboard shortcuts row
        HBox shortcutsRow = new HBox(12);
        shortcutsRow.getStyleClass().add("settings-provider-row");
        shortcutsRow.setAlignment(Pos.CENTER_LEFT);

        StackPane shortcutsIconBox = buildSettingsIconBox(FontAwesomeSolid.KEYBOARD, AppTheme.NEUTRAL);
        VBox shortcutsInfo = new VBox(2);
        Label shortcutsName = new Label("Keyboard Shortcuts");
        shortcutsName.getStyleClass().add("label-section-header");
        Label shortcutsDesc = new Label("View all keyboard shortcuts and accelerators (Ctrl+/)");
        shortcutsDesc.getStyleClass().add("label-caption");
        shortcutsInfo.getChildren().addAll(shortcutsName, shortcutsDesc);
        HBox.setHgrow(shortcutsInfo, Priority.ALWAYS);

        Button viewShortcutsBtn = new Button("View All");
        FontIcon viewShortcutsIcon = new FontIcon(FontAwesomeSolid.EYE);
        viewShortcutsIcon.setIconSize(12);
        viewShortcutsBtn.setGraphic(viewShortcutsIcon);
        viewShortcutsBtn.getStyleClass().addAll("button");
        viewShortcutsBtn.setOnAction(e -> {
            if (shortcutLegend != null) {
                shortcutLegend.toggle();
            }
        });

        Button rebindShortcutsBtn = new Button("Customize");
        FontIcon rebindIcon = new FontIcon(FontAwesomeSolid.SLIDERS_H);
        rebindIcon.setIconSize(12);
        rebindShortcutsBtn.setGraphic(rebindIcon);
        rebindShortcutsBtn.getStyleClass().addAll("button", "button-primary");
        rebindShortcutsBtn.setOnAction(e -> {
            com.agency.mtacontrol.ui.components.KeyboardShortcutsDialog dlg =
                    new com.agency.mtacontrol.ui.components.KeyboardShortcutsDialog(
                            contentArea.getScene() != null ? contentArea.getScene().getWindow() : null);
            dlg.showAndWait();
        });

        shortcutsRow.getChildren().addAll(shortcutsIconBox, shortcutsInfo, viewShortcutsBtn, rebindShortcutsBtn);

        // Version info row
        HBox versionRow = new HBox(12);
        versionRow.getStyleClass().add("settings-info-row");
        versionRow.setAlignment(Pos.CENTER_LEFT);
        versionRow.setPadding(new Insets(12, 16, 12, 16));

        StackPane verIconBox = buildSettingsIconBox(FontAwesomeSolid.INFO_CIRCLE, AppTheme.INFO);
        VBox verInfo = new VBox(2);
        Label verName = new Label("MTA Control Center");
        verName.getStyleClass().add("label-section-header");
        Label verDesc = new Label("Version 1.0.0 - Professional Email Infrastructure Management");
        verDesc.getStyleClass().add("label-caption");
        verInfo.getChildren().addAll(verName, verDesc);
        versionRow.getChildren().addAll(verIconBox, verInfo);

        appRows.getChildren().addAll(themeRow, densityRow, contrastRow, soundRow, alertsRow, schedRow, reportRow, shortcutsRow, versionRow);
        appCard.getChildren().add(appRows);

        // ===== Team Sync Card =====
        VBox teamSyncCard = buildTeamSyncCard();

        // Layout: two columns
        HBox row1 = new HBox(20);
        VBox leftCol = new VBox(20, awsCard, secCard);
        VBox rightCol = new VBox(20, dnsCard, teamSyncCard, appCard);
        HBox.setHgrow(leftCol, Priority.ALWAYS);
        HBox.setHgrow(rightCol, Priority.ALWAYS);
        row1.getChildren().addAll(leftCol, rightCol);

        view.getChildren().addAll(header, row1);

        // Staggered fade-in for settings sections
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(60, header, leftCol, rightCol).play();

        scrollPane.setContent(view);
        // Wrap in a StackPane to satisfy Pane return type
        StackPane wrapper = new StackPane(scrollPane);
        return wrapper;
    }

    /**
     * Builds the Team Sync card for the Settings page.
     */
    private VBox buildTeamSyncCard() {
        VBox card = buildSettingsCard("Team Sync", FontAwesomeSolid.USERS, AppTheme.INFO);

        VBox rows = new VBox(0);

        boolean configured = syncConfigStore != null && syncConfigStore.exists();

        if (configured && s3SyncService != null) {
            // ---- Configured: show status and actions ----
            TeamSyncConfig config = s3SyncService.getConfig();

            // Status row
            HBox statusRow = new HBox(12);
            statusRow.getStyleClass().add("settings-provider-row");
            statusRow.setAlignment(Pos.CENTER_LEFT);

            StackPane statusIconBox = buildSettingsIconBox(FontAwesomeSolid.CHECK_CIRCLE, AppTheme.SUCCESS);
            VBox statusInfo = new VBox(2);
            Label statusName = new Label("Connected");
            statusName.getStyleClass().add("label-section-header");
            String bucketDisplay = config != null ? config.getBucket() + " / " + config.getRegion() : "Configured";
            Label statusDesc = new Label(bucketDisplay);
            statusDesc.getStyleClass().add("label-caption");
            statusInfo.getChildren().addAll(statusName, statusDesc);
            HBox.setHgrow(statusInfo, Priority.ALWAYS);

            statusRow.getChildren().addAll(statusIconBox, statusInfo);

            // Sync Now row
            HBox syncRow = new HBox(12);
            syncRow.getStyleClass().add("settings-provider-row");
            syncRow.setAlignment(Pos.CENTER_LEFT);

            StackPane syncIconBox = buildSettingsIconBox(FontAwesomeSolid.SYNC, AppTheme.PRIMARY);
            VBox syncInfo = new VBox(2);
            Label syncName = new Label("Sync Now");
            syncName.getStyleClass().add("label-section-header");
            Label syncDesc = new Label("Push current vault to remote");
            syncDesc.getStyleClass().add("label-caption");
            syncInfo.getChildren().addAll(syncName, syncDesc);
            HBox.setHgrow(syncInfo, Priority.ALWAYS);

            Button syncBtn = new Button("Sync");
            syncBtn.getStyleClass().addAll("button", "button-primary");
            syncBtn.setOnAction(e -> {
                syncBtn.setText("Syncing...");
                java.util.concurrent.CompletableFuture.runAsync(() -> {
                    try {
                        byte[] vaultBytes = vaultService.getEncryptedVaultBytes();
                        byte[] usersBytes = userService.getEncryptedUsersVaultBytes();
                        String username = sessionManager.getCurrentUser() != null
                                ? sessionManager.getCurrentUser().getUsername() : "unknown";
                        var result = s3SyncService.pushBoth(vaultBytes, usersBytes, username);
                        Platform.runLater(() -> {
                            syncBtn.setText("Sync");
                            if (result.isSuccess()) {
                                ToastNotification.success("Synced successfully");
                            } else {
                                ToastNotification.warning("Sync: " + result.message());
                            }
                        });
                    } catch (Exception ex) {
                        log.warn("Manual sync failed", ex);
                        Platform.runLater(() -> {
                            syncBtn.setText("Sync");
                            ToastNotification.error("Sync failed");
                        });
                    }
                });
            });
            PermissionGuard.bindDisable(syncBtn, Permission.TEAM_SYNC_MANAGE);
            syncRow.getChildren().addAll(syncIconBox, syncInfo, syncBtn);

            // Generate Join Code row
            HBox joinCodeRow = new HBox(12);
            joinCodeRow.getStyleClass().add("settings-provider-row");
            joinCodeRow.setAlignment(Pos.CENTER_LEFT);

            StackPane codeIconBox = buildSettingsIconBox(FontAwesomeSolid.SHARE_ALT, AppTheme.ACCENT);
            VBox codeInfo = new VBox(2);
            Label codeName = new Label("Team Join Code");
            codeName.getStyleClass().add("label-section-header");
            Label codeDesc = new Label("Generate a code for team members to join");
            codeDesc.getStyleClass().add("label-caption");
            codeInfo.getChildren().addAll(codeName, codeDesc);
            HBox.setHgrow(codeInfo, Priority.ALWAYS);

            Button generateBtn = new Button("Generate");
            generateBtn.getStyleClass().addAll("button", "button-primary");
            generateBtn.setOnAction(e -> {
                try {
                    if (config == null || !config.isConfigured()) {
                        ToastNotification.error("Team sync not fully configured");
                        return;
                    }
                    String code = S3SyncService.generateJoinCode(config);

                    // Show dialog with the join code
                    javafx.scene.control.Dialog<Void> dialog = new javafx.scene.control.Dialog<>();
                    dialog.setTitle("Team Join Code");
                    dialog.setHeaderText("Share this code with team members");
                    dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);

                    VBox content = new VBox(12);
                    content.setPadding(new javafx.geometry.Insets(12));

                    Label instructions = new Label("Team members can use this code to join your shared vault.\nThe code contains your S3 bucket, region, and credentials.");
                    instructions.setWrapText(true);
                    instructions.getStyleClass().add("label-form-field");

                    javafx.scene.control.TextArea codeArea = new javafx.scene.control.TextArea(code);
                    codeArea.setEditable(false);
                    codeArea.setWrapText(true);
                    codeArea.setPrefRowCount(4);
                    codeArea.setStyle("-fx-font-family: monospace; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");

                    Button copyBtn = new Button("Copy to Clipboard");
                    copyBtn.getStyleClass().addAll("button", "button-primary");
                    copyBtn.setOnAction(ev -> {
                        javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
                        cc.putString(code);
                        javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
                        copyBtn.setText("Copied!");
                        copyBtn.setDisable(true);
                    });

                    content.getChildren().addAll(instructions, codeArea, copyBtn);
                    dialog.getDialogPane().setContent(content);
                    dialog.getDialogPane().setPrefWidth(520);
                    dialog.showAndWait();
                } catch (Exception ex) {
                    log.error("Failed to generate join code", ex);
                    ToastNotification.error("Failed to generate join code: " + ex.getMessage());
                }
            });
            PermissionGuard.bindDisable(generateBtn, Permission.TEAM_SYNC_MANAGE);
            joinCodeRow.getChildren().addAll(codeIconBox, codeInfo, generateBtn);

            // Leave Team row
            HBox leaveRow = new HBox(12);
            leaveRow.getStyleClass().add("settings-provider-row");
            leaveRow.setAlignment(Pos.CENTER_LEFT);

            StackPane leaveIconBox = buildSettingsIconBox(FontAwesomeSolid.SIGN_OUT_ALT, AppTheme.DANGER);
            VBox leaveInfo = new VBox(2);
            Label leaveName = new Label("Leave Team");
            leaveName.getStyleClass().add("label-section-header");
            Label leaveDesc = new Label("Disconnect from remote vault (local data preserved)");
            leaveDesc.getStyleClass().add("label-caption");
            leaveInfo.getChildren().addAll(leaveName, leaveDesc);
            HBox.setHgrow(leaveInfo, Priority.ALWAYS);

            Button leaveBtn = new Button("Leave");
            leaveBtn.getStyleClass().addAll("button", "button-danger");
            leaveBtn.setOnAction(e -> {
                if (ConfirmationDialog.showWarning("Leave Team",
                        "Disconnect from remote vault?\n\nYour local vault will be preserved but will no longer sync.")) {
                    try {
                        s3SyncService.shutdown();
                        syncConfigStore.delete();
                        ToastNotification.success("Disconnected from team vault");
                        // Refresh settings view
                        setContent(buildSettingsView());
                    } catch (Exception ex) {
                        log.error("Failed to leave team", ex);
                        ToastNotification.error("Failed to disconnect");
                    }
                }
            });
            PermissionGuard.bindDisable(leaveBtn, Permission.TEAM_SYNC_MANAGE);
            leaveRow.getChildren().addAll(leaveIconBox, leaveInfo, leaveBtn);

            rows.getChildren().addAll(statusRow, syncRow, joinCodeRow, leaveRow);
        } else {
            // ---- Not configured: show setup button ----
            HBox setupRow = new HBox(12);
            setupRow.getStyleClass().add("settings-provider-row");
            setupRow.setAlignment(Pos.CENTER_LEFT);

            StackPane setupIconBox = buildSettingsIconBox(FontAwesomeSolid.CLOUD_UPLOAD_ALT, AppTheme.INFO);
            VBox setupInfo = new VBox(2);
            Label setupName = new Label("Not Configured");
            setupName.getStyleClass().add("label-section-header");
            Label setupDesc = new Label("Set up S3-based team vault synchronization");
            setupDesc.getStyleClass().add("label-caption");
            setupInfo.getChildren().addAll(setupName, setupDesc);
            HBox.setHgrow(setupInfo, Priority.ALWAYS);

            Button setupBtn = new Button("Set Up");
            setupBtn.getStyleClass().addAll("button", "button-primary");
            setupBtn.setOnAction(e -> {
                java.nio.file.Path dataDir = java.nio.file.Paths.get(
                        System.getProperty("user.home"), ".config", "mta-control-center-preview");
                // Only one admin should be reconfiguring team-sync at a time
                // — two concurrent rewires could leave the bucket in a
                // half-configured state. Lock is best-effort: if sync isn't
                // active yet (first-time setup), we skip the lock.
                Window setupOwner = setupBtn.getScene() != null ? setupBtn.getScene().getWindow() : null;
                com.agency.mtacontrol.service.sync.ResourceLockService.Lease setupLease = null;
                if (com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) {
                    setupLease = com.agency.mtacontrol.ui.components.diagnostics.LockedEditGuard
                            .acquireOrPrompt(setupOwner, "team-sync-setup", 300, "Team Sync configuration");
                    if (setupLease == null) return; // admin cancelled
                }
                final com.agency.mtacontrol.service.sync.ResourceLockService.Lease releaseMe = setupLease;
                TeamSyncSetupDialog dialog = new TeamSyncSetupDialog(vaultService, userService, dataDir, syncConfigStore);
                var result = dialog.showAndWait();
                if (releaseMe != null) releaseMe.release();
                result.ifPresent(config -> {
                    try {
                        // Initialize S3SyncService with the new config
                        if (s3SyncService == null) {
                            s3SyncService = new S3SyncService(dataDir, syncConfigStore);
                        }
                        s3SyncService.initialize(config);
                        com.agency.mtacontrol.service.sync.PersonalFileSyncHook
                                .setService(s3SyncService);
                        // Hand the freshly-initialized sync service to op-guard consumers
                        // so subsequent bulk renames pause polling while running.
                        RenameTableIntegration.setSyncService(s3SyncService);
                        ToastNotification.success("Team sync configured successfully");
                        // Refresh settings view
                        setContent(buildSettingsView());
                    } catch (Exception ex) {
                        log.error("Failed to initialize sync after setup", ex);
                        ToastNotification.error("Failed to initialize sync");
                    }
                });
            });
            PermissionGuard.bindDisable(setupBtn, Permission.TEAM_SYNC_MANAGE);
            setupRow.getChildren().addAll(setupIconBox, setupInfo, setupBtn);

            rows.getChildren().add(setupRow);
        }

        card.getChildren().add(rows);
        return card;
    }

    /**
     * Builds the Cloud Accounts card for the Settings page showing all configured accounts.
     */
    private VBox buildCloudAccountsCard() {
        VBox card = buildSettingsCard("Cloud Accounts", FontAwesomeSolid.CLOUD, AppTheme.PRIMARY);

        VBox accountRows = new VBox(0);
        List<CloudAccount> accounts = cloudAccountRegistry.getVisibleAccounts();

        if (accounts.isEmpty()) {
            HBox emptyRow = new HBox();
            emptyRow.setAlignment(Pos.CENTER);
            emptyRow.setPadding(new Insets(24, 16, 24, 16));
            Label emptyLabel = new Label("No cloud accounts configured");
            emptyLabel.getStyleClass().add("label-form-field");
            emptyRow.getChildren().add(emptyLabel);
            accountRows.getChildren().add(emptyRow);
        } else {
            for (CloudAccount account : accounts) {
                accountRows.getChildren().add(buildCloudAccountRow(account));
            }
        }

        card.getChildren().add(accountRows);

        // Footer with Add Account button
        HBox footer = new HBox();
        footer.getStyleClass().add("settings-card-footer");
        footer.setAlignment(Pos.CENTER_RIGHT);
        Button addBtn = new Button("Add Account");
        addBtn.getStyleClass().addAll("button", "button-primary");
        FontIcon addIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addIcon.setIconSize(13);
        addBtn.setGraphic(addIcon);
        PermissionGuard.guard(addBtn, Permission.CREDENTIALS_MANAGE, "add cloud accounts", () -> {
            openAddAccountDialog();
            showSettings();
        });
        footer.getChildren().add(addBtn);
        card.getChildren().add(footer);

        return card;
    }

    /**
     * Builds a single account row for the Cloud Accounts settings card.
     */
    private HBox buildCloudAccountRow(CloudAccount account) {
        HBox row = new HBox(12);
        row.getStyleClass().add("settings-provider-row");
        row.setAlignment(Pos.CENTER_LEFT);

        // Provider icon
        boolean isAzure = account.getProvider() == CloudAccount.Provider.AZURE;
        String providerColor = isAzure ? "#0078D4" : AppTheme.WARNING;
        StackPane iconBox = buildSettingsIconBox(FontAwesomeSolid.CLOUD, providerColor);

        // Account info: alias + role/subscription
        VBox info = new VBox(2);
        Label nameLabel = new Label(account.getDisplayName());
        nameLabel.getStyleClass().add("label-form-field");

        String detail;
        if (isAzure) {
            detail = account.getAzureSubscriptionId() != null ? truncateMiddle(account.getAzureSubscriptionId(), 36) : "Azure";
        } else if (account.isVaultCredentialMode() && account.getVaultAccessKeyId() != null) {
            detail = maskAccessKey(account.getVaultAccessKeyId()) + " • " + (account.getRegion() != null ? account.getRegion().id() : "");
        } else {
            detail = (account.getRoleArn() != null ? truncateMiddle(account.getRoleArn(), 36) : "AWS");
        }
        Label detailLabel = new Label(detail);
        detailLabel.getStyleClass().add("label-helper");
        info.getChildren().addAll(nameLabel, detailLabel);
        HBox.setHgrow(info, Priority.ALWAYS);

        // Credential mode badge
        StatusBadge credBadge = account.isVaultCredentialMode()
                ? new StatusBadge("Vault", StatusBadge.Status.ACTIVE, StatusBadge.Style.PILL)
                : new StatusBadge("Profile", StatusBadge.Status.INACTIVE, StatusBadge.Style.PILL);

        // Session status badge
        AWSSessionManager sm = cloudAccountRegistry.getSessionManager(account);
        boolean connected = sm != null && sm.hasActiveSession();
        StatusBadge statusBadge = connected
                ? StatusBadge.success("Connected")
                : new StatusBadge("Disconnected", StatusBadge.Status.INACTIVE, StatusBadge.Style.PILL);

        // Action buttons
        Button connectBtn = new Button();
        FontIcon connectIcon = new FontIcon(connected ? FontAwesomeSolid.POWER_OFF : FontAwesomeSolid.PLUG);
        connectIcon.setIconSize(13);
        connectIcon.setIconColor(connected ? Color.web(AppTheme.DANGER) : Color.web(providerColor));
        connectBtn.setGraphic(connectIcon);
        connectBtn.getStyleClass().addAll("button", "button-toolbar");
        connectBtn.setTooltip(new Tooltip(connected ? "Disconnect" : "Connect"));
        connectBtn.setOnAction(e -> {
            if (connected) {
                if (sm != null) sm.endSession();
            } else {
                openMFASessionDialogForAccount(account);
            }
            showSettings();
        });

        Button editBtn = new Button();
        FontIcon editIcon = new FontIcon(FontAwesomeSolid.PEN);
        editIcon.setIconSize(13);
        editIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        editBtn.setGraphic(editIcon);
        editBtn.getStyleClass().addAll("button", "button-toolbar");
        editBtn.setTooltip(new Tooltip("Edit Account"));
        PermissionGuard.guard(editBtn, Permission.CREDENTIALS_MANAGE, "edit cloud accounts", () -> {
            openEditAccountDialog(account);
            showSettings();
        });

        Button deleteBtn = new Button();
        FontIcon deleteIcon = new FontIcon(FontAwesomeSolid.TRASH_ALT);
        deleteIcon.setIconSize(13);
        deleteIcon.setIconColor(Color.web(AppTheme.DANGER));
        deleteBtn.setGraphic(deleteIcon);
        deleteBtn.getStyleClass().addAll("button", "button-toolbar");
        deleteBtn.setTooltip(new Tooltip("Remove Account"));
        PermissionGuard.guard(deleteBtn, Permission.CREDENTIALS_MANAGE, "remove cloud accounts", () -> {
            deleteAccountWithConfirmation(account);
            showSettings();
        });

        HBox actions = new HBox(4, connectBtn, editBtn, deleteBtn);
        actions.setAlignment(Pos.CENTER_RIGHT);

        row.getChildren().addAll(iconBox, info, credBadge, statusBadge, actions);
        return row;
    }

    /**
     * Builds a settings card with a styled header.
     */
    private VBox buildSettingsCard(String titleText, FontAwesomeSolid icon, String iconColor) {
        VBox card = new VBox(0);
        card.getStyleClass().add("settings-card");

        HBox header = new HBox(12);
        header.getStyleClass().add("settings-card-header");
        header.setAlignment(Pos.CENTER_LEFT);

        StackPane iconBox = buildSettingsIconBox(icon, iconColor);

        Label cardTitle = new Label(titleText);
        cardTitle.getStyleClass().add("label-subtitle");

        header.getChildren().addAll(iconBox, cardTitle);
        card.getChildren().add(header);

        return card;
    }

    /**
     * Builds a colored icon box for settings items.
     */
    private StackPane buildSettingsIconBox(FontAwesomeSolid icon, String bgColor) {
        StackPane iconBox = new StackPane();
        iconBox.getStyleClass().add("settings-icon-box");
        iconBox.setStyle("-fx-background-color: " + bgColor + "20;");
        FontIcon fontIcon = new FontIcon(icon);
        fontIcon.setIconSize(16);
        fontIcon.setIconColor(Color.web(bgColor));
        iconBox.getChildren().add(fontIcon);
        return iconBox;
    }

    /**
     * Builds an info row showing a key-value pair with optional status badge.
     */
    private HBox buildSettingsInfoRow(FontAwesomeSolid icon, String label, String value, StatusBadge badge) {
        HBox row = new HBox(12);
        row.getStyleClass().add("settings-info-row");
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(10, 16, 10, 16));

        FontIcon rowIcon = new FontIcon(icon);
        rowIcon.setIconSize(14);
        rowIcon.setIconColor(Color.web(AppTheme.NEUTRAL));

        Label nameLabel = new Label(label);
        nameLabel.getStyleClass().add("label-form-field");
        nameLabel.setMinWidth(120);

        Label valueLabel = new Label(value);
        valueLabel.getStyleClass().add("label-form-field");
        HBox.setHgrow(valueLabel, Priority.ALWAYS);

        row.getChildren().addAll(rowIcon, nameLabel, valueLabel);
        if (badge != null) {
            row.getChildren().add(badge);
        }

        return row;
    }

    /**
     * Builds a DNS provider row with icon, name, status badge, and configure button.
     */
    private HBox buildDnsProviderRow(String name, FontAwesomeSolid icon, String brandColor,
                                      DnsCredentialsDialog.DnsProvider provider) {
        HBox row = new HBox(12);
        row.getStyleClass().add("settings-provider-row");
        row.setAlignment(Pos.CENTER_LEFT);

        StackPane iconBox = new StackPane();
        iconBox.getStyleClass().add("settings-icon-box");
        iconBox.setStyle("-fx-background-color: " + brandColor + "20;");
        FontIcon providerIcon = new FontIcon(icon);
        providerIcon.setIconSize(16);
        providerIcon.setIconColor(Color.web(brandColor));
        iconBox.getChildren().add(providerIcon);

        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("label-section-header");
        HBox.setHgrow(nameLabel, Priority.ALWAYS);

        // Check if configured
        boolean configured = isDnsProviderConfigured(provider);
        StatusBadge badge = configured
            ? StatusBadge.success("Configured")
            : new StatusBadge("Not Configured", StatusBadge.Status.INACTIVE, StatusBadge.Style.PILL);

        Button configBtn = new Button("Configure");
        configBtn.getStyleClass().addAll("button", "button-toolbar");
        configBtn.setOnAction(e -> {
            if (DnsCredentialsDialog.show(provider, vaultService)) {
                ToastNotification.success(name + " credentials saved");
                showSettings(); // Refresh to show updated status
            }
        });

        row.getChildren().addAll(iconBox, nameLabel, badge, configBtn);
        return row;
    }

    /**
     * Checks if a DNS provider has credentials configured in the vault.
     */
    private boolean isDnsProviderConfigured(DnsCredentialsDialog.DnsProvider provider) {
        try {
            var vault = vaultService.getCurrentVault();
            if (vault == null || vault.getVisibleCredentials() == null) return false;

            Class<?> credClass = switch (provider) {
                case CLOUDFLARE -> Credentials.CloudflareCredentials.class;
                case DESEC -> Credentials.DesecCredentials.class;
                case NAMECHEAP -> Credentials.NamecheapCredentials.class;
                case GODADDY -> Credentials.GodaddyCredentials.class;
            };

            return vault.getVisibleCredentials().stream().anyMatch(c -> credClass.isInstance(c));
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Truncates a string in the middle, preserving start and end.
     */
    private String truncateMiddle(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) return text;
        int half = (maxLen - 3) / 2;
        return text.substring(0, half) + "..." + text.substring(text.length() - half);
    }

    /**
     * Masks an AWS access key for safe display: AKIA****MPLE
     */
    private String maskAccessKey(String key) {
        if (key == null || key.length() < 8) return "****";
        return key.substring(0, 4) + "****" + key.substring(key.length() - 4);
    }

    /**
     * User management view (Admin only).
     */
    /**
     * Team Activity dashboard — admin-only full-screen monitoring view.
     * Shows live operations + unified activity feed + productivity metrics.
     */
    private void showTeamActivity() {
        if (!PermissionGuard.executeIfPermitted(Permission.USERS_MANAGE, "view team activity", () -> {})) return;
        breadcrumbNav.setPath("Admin", "Team Activity");
        com.agency.mtacontrol.ui.components.diagnostics.TeamActivityDashboard dash =
                new com.agency.mtacontrol.ui.components.diagnostics.TeamActivityDashboard(
                        com.agency.mtacontrol.service.OperationManager.getInstance(),
                        vaultService.getVaultPath().getParent());
        setContent(dash);
    }

    private void showUserManagement() {
        if (!PermissionGuard.executeIfPermitted(Permission.USERS_MANAGE, "access user management", () -> {})) return;
        breadcrumbNav.setPath("Admin", "User Management");
        setContent(buildUserManagementView());
        enableDetach("user-mgmt", "User Management", this::buildUserManagementView);
    }

    private Pane buildUserManagementView() {
        VBox view = new VBox(16);

        Label title = new Label("User Management");
        title.getStyleClass().add("page-title");

        Label subtitle = new Label("Manage application users and their permissions");
        subtitle.getStyleClass().add("page-subtitle");

        // Action bar
        HBox actionBar = new HBox(12);
        Button addUserBtn = new Button("Add User");
        addUserBtn.getStyleClass().addAll("button", "button-primary");

        // Team Dashboard — visual oversight of all users + per-user drill-down
        Button teamDashBtn = new Button("Team Dashboard");
        FontIcon teamIcon = new FontIcon(FontAwesomeSolid.USERS);
        teamIcon.setIconSize(13);
        teamDashBtn.setGraphic(teamIcon);
        teamDashBtn.getStyleClass().addAll("button", "button-ghost");
        teamDashBtn.setOnAction(ev ->
                com.agency.mtacontrol.ui.components.diagnostics.TeamDashboardDialog.open(
                        root.getScene().getWindow(), userService, vaultService));

        FontIcon addIcon = new FontIcon(FontAwesomeSolid.USER_PLUS);
        addIcon.setIconSize(14);
        addIcon.setIconColor(Color.WHITE);
        addUserBtn.setGraphic(addIcon);
        PermissionGuard.guard(addUserBtn, Permission.USERS_MANAGE, "add users", () -> {
            java.nio.file.Path dataDir = java.nio.file.Paths.get(
                    System.getProperty("user.home"), ".config", "mta-control-center-preview");
            AddUserDialog.UserCreationResult result = AddUserDialog.show(
                    root.getScene().getWindow(),
                    dataDir,
                    (user, password) -> {
                        // Callback to save vault user using UserService.createUser
                        try {
                            User createdUser = userService.createUser(
                                    user.getUsername(),
                                    user.getDisplayName(),
                                    user.getRole(),
                                    password
                            );
                            log.info("Vault user created: {}", user.getUsername());
                            // Generate activation code
                            try {
                                TeamSyncConfig syncCfg = null;
                                if (s3SyncService != null) {
                                    syncCfg = s3SyncService.getConfig();
                                }
                                if (syncCfg == null && syncConfigStore != null && syncConfigStore.exists()) {
                                    syncCfg = syncConfigStore.load();
                                }
                                if (syncCfg != null && syncCfg.isConfigured()) {
                                    final String activationCode = userService.generateActivationCode(
                                            createdUser.getId(), password, syncCfg);
                                    Platform.runLater(() -> showActivationCodeDialog(createdUser.getUsername(), activationCode));
                                } else {
                                    log.info("Team Sync not configured — skipping activation code generation");
                                    Platform.runLater(() -> ToastNotification.info("User created. Configure Team Sync to generate activation codes."));
                                }
                            } catch (Exception acEx) {
                                log.warn("Failed to generate activation code", acEx);
                                Platform.runLater(() -> ToastNotification.warning("User created but activation code failed: " + acEx.getMessage()));
                            }
                            // Force push users vault to S3 immediately
                            if (s3SyncService != null && s3SyncService.isInitialized()) {
                                try {
                                    byte[] encryptedUsers = userService.getEncryptedUsersVaultBytes();
                                    String pusher = sessionManager.getCurrentUser() != null ? sessionManager.getCurrentUser().getUsername() : "admin";
                                    s3SyncService.pushUsersVault(encryptedUsers, pusher);
                                    log.info("Users vault synced to S3 after user creation");
                                } catch (Exception syncEx) {
                                    log.warn("Failed to sync users vault after creation: {}", syncEx.getMessage());
                                }
                            }
                        } catch (Exception ex) {
                            log.error("Failed to save vault user", ex);
                            ToastNotification.error("Failed to save user: " + ex.getMessage());
                        }
                    },
                    fetchConfiguredDnsDomainsSnapshot()
            );
            if (result != null) {
                // Refresh the table
                showUserManagement();
            }
        });

        // License Management Button
        Button licenseManagementBtn = new Button("License & Security");
        licenseManagementBtn.setStyle("-fx-background-color: " + AppTheme.BG_DARK + "; -fx-text-fill: white;");
        FontIcon licenseIcon = new FontIcon(FontAwesomeSolid.ID_CARD);
        licenseIcon.setIconSize(14);
        licenseIcon.setIconColor(Color.WHITE);
        licenseManagementBtn.setGraphic(licenseIcon);
        licenseManagementBtn.setOnAction(e -> {
            java.nio.file.Path dataDir = java.nio.file.Paths.get(
                    System.getProperty("user.home"), ".config", "mta-control-center-preview");
            UserManagementPanel.show(root.getScene().getWindow(), dataDir);
        });

        // Search field
        TextField searchField = new TextField();
        searchField.setPromptText("Search users...");
        searchField.setPrefWidth(200);
        FontIcon searchIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        searchIcon.setIconSize(12);
        searchIcon.setIconColor(Color.GRAY);

        // Refresh button
        Button refreshBtn = new Button("Refresh");
        refreshBtn.setStyle("-fx-background-color: " + AppTheme.NEUTRAL + "; -fx-text-fill: white;");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(14);
        refreshIcon.setIconColor(Color.WHITE);
        refreshBtn.setGraphic(refreshIcon);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        actionBar.getChildren().addAll(addUserBtn, teamDashBtn, licenseManagementBtn, spacer, searchField, refreshBtn);

        // Users table
        TableView<User> table = new TableView<>();
        table.setPlaceholder(EmptyState.emptyTable("users").compact());

        TableColumn<User, String> usernameCol = new TableColumn<>("Username");
        usernameCol.setPrefWidth(150);
        usernameCol.setCellValueFactory(data ->
                new javafx.beans.property.SimpleStringProperty(data.getValue().getUsername()));

        TableColumn<User, String> displayNameCol = new TableColumn<>("Display Name");
        displayNameCol.setPrefWidth(150);
        displayNameCol.setCellValueFactory(data ->
                new javafx.beans.property.SimpleStringProperty(
                        data.getValue().getDisplayName() != null ? data.getValue().getDisplayName() : "-"));

        TableColumn<User, String> roleCol = new TableColumn<>("Role");
        roleCol.setPrefWidth(100);
        roleCol.setCellValueFactory(data ->
                new javafx.beans.property.SimpleStringProperty(data.getValue().getRole().getDisplayName()));

        TableColumn<User, String> statusCol = new TableColumn<>("Status");
        statusCol.setPrefWidth(80);
        statusCol.setCellValueFactory(data ->
                new javafx.beans.property.SimpleStringProperty(data.getValue().isActive() ? "Active" : "Inactive"));
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    if ("Active".equals(item)) {
                        setStyle("-fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-weight: bold;");
                    } else {
                        getStyleClass().add("danger-text-bold");
                    }
                }
            }
        });

        TableColumn<User, String> createdCol = new TableColumn<>("Created");
        createdCol.setPrefWidth(120);
        createdCol.setCellValueFactory(data ->
                new javafx.beans.property.SimpleStringProperty(
                        data.getValue().getCreatedAt() != null ?
                                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
                                        .format(data.getValue().getCreatedAt().atZone(java.time.ZoneId.systemDefault())) : "N/A"));

        TableColumn<User, String> lastLoginCol = new TableColumn<>("Last Login");
        lastLoginCol.setPrefWidth(120);
        lastLoginCol.setCellValueFactory(data ->
                new javafx.beans.property.SimpleStringProperty(
                        data.getValue().getLastLoginAt() != null ?
                                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                                        .format(data.getValue().getLastLoginAt().atZone(java.time.ZoneId.systemDefault())) : "Never"));

        // Actions column
        TableColumn<User, Void> actionsCol = new TableColumn<>("Actions");
        actionsCol.setPrefWidth(150);
        actionsCol.setCellFactory(col -> new TableCell<>() {
            private final Button viewBtn = new Button();
            private final Button editBtn = new Button();
            private final Button deleteBtn = new Button();
            private final HBox buttons = new HBox(4, viewBtn, editBtn, deleteBtn);

            {
                buttons.setAlignment(Pos.CENTER);

                FontIcon viewIcon = new FontIcon(FontAwesomeSolid.EYE);
                viewIcon.setIconSize(12);
                viewBtn.setGraphic(viewIcon);
                viewBtn.setStyle("-fx-background-color: " + AppTheme.INFO + "; -fx-padding: 4 8;");
                viewBtn.setTooltip(new Tooltip("View Details"));

                FontIcon editIcon = new FontIcon(FontAwesomeSolid.EDIT);
                editIcon.setIconSize(12);
                editBtn.setGraphic(editIcon);
                editBtn.setStyle("-fx-background-color: " + AppTheme.WARNING + "; -fx-padding: 4 8;");
                editBtn.setTooltip(new Tooltip("Edit User"));

                FontIcon deleteIcon = new FontIcon(FontAwesomeSolid.TRASH_ALT);
                deleteIcon.setIconSize(12);
                deleteBtn.setGraphic(deleteIcon);
                deleteBtn.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-padding: 4 8;");
                deleteBtn.setTooltip(new Tooltip("Delete User"));

                viewBtn.setOnAction(e -> {
                    User user = getTableView().getItems().get(getIndex());
                    openUserDetails(user);
                });

                editBtn.setOnAction(e -> {
                    User user = getTableView().getItems().get(getIndex());
                    openUserDetails(user);
                });

                deleteBtn.setOnAction(e -> {
                    User user = getTableView().getItems().get(getIndex());
                    confirmDeleteUser(user);
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    User user = getTableView().getItems().get(getIndex());
                    // Disable delete for current user
                    deleteBtn.setDisable(sessionManager.getCurrentUser() != null &&
                            sessionManager.getCurrentUser().getId().equals(user.getId()));
                    setGraphic(buttons);
                }
            }
        });

        table.getColumns().addAll(usernameCol, displayNameCol, roleCol, statusCol, createdCol, lastLoginCol, actionsCol);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        // Double-click to open details
        table.setRowFactory(tv -> {
            TableRow<User> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    openUserDetails(row.getItem());
                }
            });
            return row;
        });

        // Context menu
        ContextMenu contextMenu = new ContextMenu();
        MenuItem viewItem = new MenuItem("View Details");
        viewItem.setOnAction(e -> {
            User selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) openUserDetails(selected);
        });

        MenuItem editItem = new MenuItem("Edit User");
        PermissionGuard.guard(editItem, Permission.USERS_MANAGE, "manage users", () -> {
            User selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) openUserDetails(selected);
        });

        MenuItem toggleStatusItem = new MenuItem("Toggle Status");
        PermissionGuard.guard(toggleStatusItem, Permission.USERS_MANAGE, "manage users", () -> {
            User selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) toggleUserStatus(selected, table);
        });

        MenuItem resetPwdItem = new MenuItem("Reset Password");
        PermissionGuard.guard(resetPwdItem, Permission.USERS_MANAGE, "manage users", () -> {
            User selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) resetUserPassword(selected);
        });

        MenuItem genLicenseItem = new MenuItem("Generate License");
        PermissionGuard.guard(genLicenseItem, Permission.USERS_MANAGE, "manage users", () -> {
            User selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) generateLicenseForUser(selected);
        });

        MenuItem revokeItem = com.agency.mtacontrol.ui.ContextMenuBuilder.makeDangerItem(
            "Revoke License", FontAwesomeSolid.BAN, null);
        PermissionGuard.guard(revokeItem, Permission.USERS_MANAGE, "revoke licenses", () -> {
            User selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                boolean confirmed = DialogUtils.showDangerConfirmation(
                        "Revoke License",
                        "Revoke access for " + selected.getUsername() + "?",
                        "This will prevent them from logging in. Takes effect on their next Team Sync.",
                        "Revoke");
                if (confirmed) {
                    try {
                        java.nio.file.Path licDataDir = java.nio.file.Paths.get(
                                System.getProperty("user.home"), ".config", "mta-control-center-preview");
                        LicenseManager.getInstance(licDataDir).revokeLicense(selected.getId());
                        vaultService.getCurrentVault().getSettings().setRevokedLicenseIds(
                                LicenseManager.getInstance(licDataDir).exportRevokedIds());
                        vaultService.saveCurrentVaultAsync();
                        ToastNotification.success("License revoked for " + selected.getUsername());
                        UserSession.getInstance().audit(UserSession.AuditAction.LICENSE_REVOKE,
                                "Revoked license for: " + selected.getUsername());
                    } catch (Exception ex) {
                        ToastNotification.error("Failed to revoke license: " + ex.getMessage());
                    }
                }
            }
        });

        MenuItem deleteItem = com.agency.mtacontrol.ui.ContextMenuBuilder.makeDangerItem(
            "Delete User", FontAwesomeSolid.USER_TIMES, null);
        PermissionGuard.guard(deleteItem, Permission.USERS_MANAGE, "manage users", () -> {
            User selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) confirmDeleteUser(selected);
        });

        contextMenu.getItems().addAll(viewItem, editItem, new SeparatorMenuItem(),
                toggleStatusItem, resetPwdItem, genLicenseItem, revokeItem, new SeparatorMenuItem(), deleteItem);
        table.setContextMenu(contextMenu);

        // Load users
        javafx.collections.ObservableList<User> allUsers = javafx.collections.FXCollections.observableArrayList();
        try {
            allUsers.addAll(userService.getAllUsers());
            table.setItems(allUsers);
        } catch (Exception e) {
            log.error("Failed to load users", e);
            table.setPlaceholder(EmptyState.error("Failed to load users").compact());
        }

        // Search filter
        searchField.textProperty().addListener((obs, old, newValue) -> {
            if (newValue == null || newValue.isEmpty()) {
                table.setItems(allUsers);
            } else {
                String filter = newValue.toLowerCase();
                javafx.collections.ObservableList<User> filtered = allUsers.filtered(user ->
                        user.getUsername().toLowerCase().contains(filter) ||
                        (user.getDisplayName() != null && user.getDisplayName().toLowerCase().contains(filter)) ||
                        (user.getEmail() != null && user.getEmail().toLowerCase().contains(filter))
                );
                table.setItems(filtered);
            }
        });

        // Refresh action
        refreshBtn.setOnAction(e -> {
            allUsers.clear();
            try {
                allUsers.addAll(userService.getAllUsers());
            } catch (Exception ex) {
                log.error("Failed to refresh users", ex);
                ToastNotification.error("Failed to refresh users");
            }
        });

        VBox.setVgrow(table, Priority.ALWAYS);

        // Role legend
        VBox legendContainer = new VBox(8);
        legendContainer.setStyle("-fx-padding: 12; -fx-background-color: " + AppTheme.bgPrimary() + "; -fx-background-radius: 4;");

        Label legendTitle = new Label("Vault-Based Roles:");
        legendTitle.getStyleClass().add("label-field");

        HBox legendBox = new HBox(24);
        legendBox.getChildren().addAll(
                buildRoleLegendItem("ADMIN", "Full access - AWS config, user management, all operations", AppTheme.DANGER),
                buildRoleLegendItem("OPERATOR", "Operations access - Can start sessions and execute operations", "#0073bb"),
                buildRoleLegendItem("VIEWER", "Read-only access - Dashboard and viewing only", "#545b64")
        );

        Label licenseTitle = new Label("License-Based Roles (click 'License & Security' for details):");
        licenseTitle.getStyleClass().add("label-field");
        licenseTitle.setStyle("-fx-padding: 8 0 0 0;");

        HBox licenseBox = new HBox(16);
        licenseBox.getChildren().addAll(
                buildRoleLegendItem("SUPER_ADMIN", "Full system + user management", "#8B0000"),
                buildRoleLegendItem("ADMIN", "Full operations", AppTheme.DANGER),
                buildRoleLegendItem("OPERATOR", "Execute operations", "#0073bb"),
                buildRoleLegendItem("DNS_MANAGER", "DNS/PTR only", "#17a2b8"),
                buildRoleLegendItem("VIEWER", "Read-only", "#545b64")
        );

        legendContainer.getChildren().addAll(legendTitle, legendBox, licenseTitle, licenseBox);

        view.getChildren().addAll(title, subtitle, actionBar, table, legendContainer);
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(50, title, actionBar, table, legendContainer).play();

        return view;
    }

    /**
     * Opens the user details dialog for viewing/editing a user.
     */
    private void openUserDetails(User user) {
        java.nio.file.Path dataDir = java.nio.file.Paths.get(
                System.getProperty("user.home"), ".config", "mta-control-center-preview");

        boolean isCurrentUser = sessionManager.getCurrentUser() != null &&
                sessionManager.getCurrentUser().getId().equals(user.getId());

        // Fetch configured DNS zones so the admin can pick which ones the
        // user may manage. Block up to 5s — if DNS discovery hangs, fall
        // back to an empty list (section hides itself).
        java.util.List<String> dnsDomains = fetchConfiguredDnsDomainsSnapshot();

        UserDetailsDialog.UserAction result = UserDetailsDialog.show(
                root.getScene().getWindow(),
                user,
                dataDir,
                userService,
                isCurrentUser,
                dnsDomains
        );

        // Refresh the view if changes were made
        if (result != null && result.getActionType() != UserDetailsDialog.ActionType.NONE) {
            log.info("User action completed: {} for user: {}", result.getActionType(), user.getUsername());
            showUserManagement();
        }
    }

    /**
     * One-shot snapshot of configured DNS zones for picker UIs. Blocks up
     * to 5 seconds — DNS discovery is normally sub-second but network
     * hiccups on Namecheap can slow it. On timeout or error, returns an
     * empty list and the dialog hides the DNS Domain Access section.
     */
    private java.util.List<String> fetchConfiguredDnsDomainsSnapshot() {
        try {
            com.agency.mtacontrol.service.dns.DnsRecordService svc =
                    new com.agency.mtacontrol.service.dns.DnsRecordService(
                            vaultService,
                            new com.agency.mtacontrol.service.dns.DnsAuditService());
            var providers = svc.getConfiguredProvidersResolved()
                    .get(5, java.util.concurrent.TimeUnit.SECONDS);
            java.util.LinkedHashSet<String> domains = new java.util.LinkedHashSet<>();
            for (var p : providers) {
                if (p.domain != null && !p.domain.isBlank()) {
                    domains.add(p.domain.toLowerCase(java.util.Locale.ROOT));
                }
            }
            return new java.util.ArrayList<>(domains);
        } catch (Exception e) {
            log.warn("DNS domain discovery failed for picker: {}", e.getMessage());
            return java.util.List.of();
        }
    }

    /**
     * Shows confirmation dialog and deletes a user.
     */
    private void confirmDeleteUser(User user) {
        if (!PermissionGuard.executeIfPermitted(Permission.USERS_MANAGE, "delete users", () -> {})) return;
        // Cannot delete current user
        if (sessionManager.getCurrentUser() != null &&
                sessionManager.getCurrentUser().getId().equals(user.getId())) {
            ToastNotification.warning("You cannot delete your own account");
            return;
        }

        if (!com.agency.mtacontrol.ui.components.diagnostics.VaultConflictPrompt
                .checkAndWarnIfStale(vaultService, "delete user '" + user.getUsername() + "'")) return;
        if (ConfirmationDialog.showDeleteConfirmation(user.getUsername())) {
            try {
                userService.deleteUser(user.getId());
                log.info("User deleted: {}", user.getUsername());
                // Force push users vault to S3 immediately
                if (s3SyncService != null && s3SyncService.isInitialized()) {
                    try {
                        byte[] encryptedUsers = userService.getEncryptedUsersVaultBytes();
                        String pusher = sessionManager.getCurrentUser() != null ? sessionManager.getCurrentUser().getUsername() : "admin";
                        s3SyncService.pushUsersVault(encryptedUsers, pusher);
                        log.info("Users vault synced to S3 after user deletion");
                    } catch (Exception syncEx) {
                        log.warn("Failed to sync users vault after deletion: {}", syncEx.getMessage());
                    }
                }
                ToastNotification.success("User '" + user.getUsername() + "' deleted successfully");
                showUserManagement();
            } catch (Exception e) {
                log.error("Failed to delete user: {}", user.getUsername(), e);
                ToastNotification.error("Failed to delete user: " + e.getMessage());
            }
        }
    }

    /**
     * Toggles a user's active status.
     */
    private void toggleUserStatus(User user, TableView<User> table) {
        // Cannot deactivate current user
        if (sessionManager.getCurrentUser() != null &&
                sessionManager.getCurrentUser().getId().equals(user.getId())) {
            ToastNotification.warning("You cannot change your own status");
            return;
        }

        boolean newStatus = !user.isActive();
        String action = newStatus ? "activate" : "deactivate";

        String message = newStatus ?
                "The user will be able to log in again." :
                "The user will not be able to log in until reactivated.";
        if (ConfirmationDialog.showWarning(
                "Do you want to " + action + " " + user.getUsername() + "?", message)) {
            try {
                user.setActive(newStatus);
                userService.updateUser(user);
                log.info("User {} {}", user.getUsername(), newStatus ? "activated" : "deactivated");
                ToastNotification.success("User " + (newStatus ? "activated" : "deactivated") + " successfully");
                table.refresh();
            } catch (Exception e) {
                log.error("Failed to toggle user status", e);
                ToastNotification.error("Failed to update user status: " + e.getMessage());
            }
        }
    }

    /**
     * Shows password reset dialog for a vault user.
     */
    private void resetUserPassword(User user) {
        Dialog<String> dialog = new Dialog<>();
        dialog.setTitle("Reset Password");
        dialog.setHeaderText("Set a new password for " + user.getUsername());
        dialog.initOwner(root.getScene().getWindow());

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new javafx.geometry.Insets(20));

        PasswordField newPwd = new PasswordField();
        newPwd.setPromptText("New password");
        newPwd.setPrefWidth(250);

        PasswordField confirmPwd = new PasswordField();
        confirmPwd.setPromptText("Confirm password");
        confirmPwd.setPrefWidth(250);

        grid.add(new Label("New Password:"), 0, 0);
        grid.add(newPwd, 1, 0);
        grid.add(new Label("Confirm Password:"), 0, 1);
        grid.add(confirmPwd, 1, 1);

        Label hint = new Label("Password must be at least 8 characters");
        hint.getStyleClass().add("label-helper");
        grid.add(hint, 1, 2);

        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        dialog.setResultConverter(btn -> {
            if (btn == ButtonType.OK) {
                String pwd = newPwd.getText();
                String confirm = confirmPwd.getText();

                if (pwd.length() < 8) {
                    ToastNotification.warning("Password must be at least 8 characters");
                    return null;
                }
                if (!pwd.equals(confirm)) {
                    ToastNotification.warning("Passwords do not match");
                    return null;
                }
                return pwd;
            }
            return null;
        });

        dialog.setOnShown(e -> newPwd.requestFocus());

        dialog.showAndWait().ifPresent(newPassword -> {
            try {
                userService.changeUserPassword(user.getId(), newPassword.toCharArray());
                log.info("Password reset for user: {}", user.getUsername());
                // Force push users vault to S3 immediately
                if (s3SyncService != null && s3SyncService.isInitialized()) {
                    try {
                        byte[] encryptedUsers = userService.getEncryptedUsersVaultBytes();
                        String pusher = sessionManager.getCurrentUser() != null ? sessionManager.getCurrentUser().getUsername() : "admin";
                        s3SyncService.pushUsersVault(encryptedUsers, pusher);
                        log.info("Users vault synced to S3 after password reset");
                    } catch (Exception syncEx) {
                        log.warn("Failed to sync users vault after password reset: {}", syncEx.getMessage());
                    }
                }
                ToastNotification.success("Password reset successfully for " + user.getUsername());
            } catch (Exception e) {
                log.error("Failed to reset password for user: {}", user.getUsername(), e);
                ToastNotification.error("Failed to reset password: " + e.getMessage());
            }
        });
    }

    /**
     * Generates a license file for a vault user.
     */
    private void generateLicenseForUser(User user) {
        // Get master password
        Dialog<String> pwdDialog = new Dialog<>();
        pwdDialog.setTitle("Master Password Required");
        pwdDialog.setHeaderText("Enter master password to sign the license");
        pwdDialog.initOwner(root.getScene().getWindow());

        PasswordField pwdField = new PasswordField();
        pwdField.setPromptText("Master password");
        pwdField.setPrefWidth(300);

        VBox content = new VBox(10);
        content.setPadding(new javafx.geometry.Insets(20));
        content.getChildren().addAll(new Label("This password is used to decrypt the signing key."), pwdField);

        pwdDialog.getDialogPane().setContent(content);
        pwdDialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        pwdDialog.setResultConverter(btn -> btn == ButtonType.OK ? pwdField.getText() : null);
        pwdDialog.setOnShown(e -> pwdField.requestFocus());

        String masterPassword = pwdDialog.showAndWait().orElse(null);
        if (masterPassword == null || masterPassword.isEmpty()) return;

        try {
            java.nio.file.Path dataDir = java.nio.file.Paths.get(
                    System.getProperty("user.home"), ".config", "mta-control-center-preview");

            LicenseManager licenseManager = LicenseManager.getInstance(dataDir);
            if (!licenseManager.canSign()) {
                licenseManager.initialize(masterPassword);
            }

            if (!licenseManager.canSign()) {
                ToastNotification.error("Cannot sign licenses. Check master password.");
                return;
            }

            // Map vault role to license role
            Role licenseRole = switch (user.getRole()) {
                case ADMIN -> Role.ADMIN;
                case OPERATOR -> Role.OPERATOR;
                case VIEWER -> Role.VIEWER;
            };

            UserLicense license = licenseManager.createLicense(
                    user.getUsername(),
                    user.getEmail() != null ? user.getEmail() : user.getUsername() + "@local",
                    licenseRole,
                    sessionManager.getCurrentUser() != null ?
                            sessionManager.getCurrentUser().getUsername() : "System",
                    365 // 1 year
            );
            license.setDisplayName(user.getDisplayName());

            // Save to file
            javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
            fileChooser.setTitle("Save License File");
            fileChooser.setInitialFileName(user.getUsername() + LicenseManager.LICENSE_EXTENSION);
            fileChooser.getExtensionFilters().add(
                    new javafx.stage.FileChooser.ExtensionFilter("MTA License Files", "*" + LicenseManager.LICENSE_EXTENSION));

            java.io.File file = fileChooser.showSaveDialog(root.getScene().getWindow());
            if (file != null) {
                licenseManager.saveLicense(license, file.toPath());
                log.info("License generated for user: {} at: {}", user.getUsername(), file.getAbsolutePath());
                ToastNotification.success("License saved to: " + file.getName());
            }

        } catch (Exception e) {
            log.error("Failed to generate license for user: {}", user.getUsername(), e);
            ToastNotification.error("Failed to generate license: " + e.getMessage());
        }
    }

    private HBox buildRoleLegendItem(String role, String description, String color) {
        HBox item = new HBox(8);
        item.setAlignment(Pos.CENTER_LEFT);

        Label badge = new Label(role);
        badge.setStyle("-fx-background-color: " + color +
                      "; -fx-text-fill: white; -fx-padding: 2 8; -fx-background-radius: 4; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");

        Label desc = new Label(description);
        desc.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + AppTheme.NEUTRAL_DARK + ";");

        item.getChildren().addAll(badge, desc);
        return item;
    }

    private void updateAwsStatusLabel(Label label) {
        if (cloudAccountRegistry.hasConfiguredAccounts() || awsSessionManager.isConfigured()) {
            if (hasActiveAwsSession()) {
                label.setText("✓ Configured (Session Active)");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(label, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
            } else {
                label.setText("✓ Configured (No Active Session)");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(label, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.WARNING);
            }
        } else {
            label.setText("○ Not configured");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(label, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.TERTIARY);
        }
    }

    private void handleSignOut() {
        if (ConfirmationDialog.showWarning("Sign Out",
                "Are you sure you want to sign out?\n\nYour session will be locked.")) {
            // Close any detached windows so they don't outlive the user session.
            try {
                com.agency.mtacontrol.ui.WindowManager.getInstance().closeAll();
            } catch (Exception ignored) {}
            sessionManager.endSession();
            UserSession.getInstance().endSession();
            try { vaultService.invalidatePerUserCaches(); } catch (Exception ignored) {}
            invalidateAwsClientFactoryCache();
            onLogout.run();
        }
    }

    /**
     * Creates a table cell that shows IP address with copy-on-click functionality.
     * Displays a copy icon on hover and copies IP to clipboard on click.
     */
    private TableCell<Server, String> createCopyableIpCell() {
        return new TableCell<>() {
            private final HBox container = new HBox(4);
            private final Label textLabel = new Label();
            private final FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);

            {
                container.setAlignment(Pos.CENTER_LEFT);
                copyIcon.setIconSize(12);
                copyIcon.setIconColor(Color.web(AppTheme.PRIMARY));
                copyIcon.setVisible(false);

                textLabel.setStyle("-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-cursor: hand;");
                container.getChildren().addAll(textLabel, copyIcon);

                // Show copy icon on hover
                container.setOnMouseEntered(e -> {
                    String text = getItem();
                    if (text != null && !text.equals("-")) {
                        copyIcon.setVisible(true);
                        textLabel.setStyle("-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-cursor: hand; -fx-underline: true;");
                    }
                });

                container.setOnMouseExited(e -> {
                    copyIcon.setVisible(false);
                    textLabel.setStyle("-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-cursor: hand;");
                });

                // Copy on click
                container.setOnMouseClicked(e -> {
                    String text = getItem();
                    if (text != null && !text.equals("-")) {
                        copyToClipboard(text);
                        ToastNotification.success("Copied: " + text);
                    }
                });
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                } else {
                    textLabel.setText(item);
                    if (item.equals("-")) {
                        textLabel.getStyleClass().add("text-tertiary");
                        container.setOnMouseClicked(null);
                    } else {
                        textLabel.setStyle("-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-cursor: hand;");
                    }
                    setGraphic(container);
                }
            }
        };
    }

    /**
     * Copy text to system clipboard.
     */
    private void showAboutDialog() {
        Dialog<Void> aboutDialog = new Dialog<>();
        aboutDialog.setTitle("About MTA Control Center");
        aboutDialog.initOwner(contentArea.getScene().getWindow());

        VBox aboutContent = new VBox(16);
        aboutContent.setPadding(new Insets(24));
        aboutContent.setAlignment(Pos.CENTER);
        aboutContent.setMinWidth(400);

        // App icon
        FontIcon appIcon = new FontIcon(FontAwesomeSolid.ENVELOPE_OPEN_TEXT);
        appIcon.setIconSize(48);
        appIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label nameLabel = new Label("MTA Control Center");
        nameLabel.getStyleClass().add("label-display-sm");

        Label versionLabel = new Label("Version 1.3.0");
        versionLabel.getStyleClass().add("label-version");

        Label descLabel = new Label("Enterprise Control Panel for Email Infrastructure Management");
        descLabel.getStyleClass().add("label-form-field");
        descLabel.setStyle("-fx-text-alignment: center;");
        descLabel.setWrapText(true);
        descLabel.setMaxWidth(350);

        Separator sep = new Separator();

        // System info
        VBox sysInfo = new VBox(6);
        sysInfo.setAlignment(Pos.CENTER_LEFT);
        sysInfo.getChildren().addAll(
            createInfoRow("Java Version", System.getProperty("java.version")),
            createInfoRow("JavaFX Version", System.getProperty("javafx.version")),
            createInfoRow("OS", System.getProperty("os.name") + " " + System.getProperty("os.arch")),
            createInfoRow("Memory", String.format("%d MB / %d MB",
                (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576,
                Runtime.getRuntime().maxMemory() / 1048576)),
            createInfoRow("Database", "H2 Embedded (v2.2)")
        );

        Label copyrightLabel = new Label("Copyright 2024-2026 Agency. All rights reserved.");
        copyrightLabel.getStyleClass().add("label-helper");

        aboutContent.getChildren().addAll(appIcon, nameLabel, versionLabel, descLabel, sep, sysInfo, copyrightLabel);

        aboutDialog.getDialogPane().setContent(aboutContent);
        aboutDialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        aboutDialog.getDialogPane().getStyleClass().add("bg-primary");
        aboutDialog.showAndWait();
    }

    private HBox createInfoRow(String label, String value) {
        HBox row = new HBox(8);
        Label lbl = new Label(label + ":");
        lbl.getStyleClass().add("label-field");
        lbl.setStyle("-fx-min-width: 120;");
        Label val = new Label(value != null ? value : "N/A");
        val.getStyleClass().add("label-caption");
        row.getChildren().addAll(lbl, val);
        return row;
    }

    private void copyToClipboard(String text) {
        if (text == null || text.isEmpty()) return;
        Clipboard clipboard = Clipboard.getSystemClipboard();
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        clipboard.setContent(content);
        ToastNotification.info("Copied: " + (text.length() > 40 ? text.substring(0, 40) + "..." : text));
    }

    private void showProfileDialog() {
        Dialog<Void> dlg = new Dialog<>();
        dlg.setTitle("My Profile");
        dlg.initOwner(contentArea.getScene().getWindow());

        User user = sessionManager.getCurrentUser();
        VBox profileContent = new VBox(12);
        profileContent.setPadding(new Insets(20));
        profileContent.getStyleClass().add("bg-primary");

        Label header = new Label("User Profile");
        header.getStyleClass().add("label-title");

        profileContent.getChildren().addAll(header,
            createProfileRow("Username", user != null ? user.getUsername() : "N/A"),
            createProfileRow("Email", user != null ? user.getEmail() : "N/A"),
            createProfileRow("Role", user != null ? user.getRole().name() : "N/A"),
            createProfileRow("Status", "Active")
        );

        dlg.getDialogPane().setContent(profileContent);
        dlg.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dlg.getDialogPane().setPrefWidth(400);
        dlg.showAndWait();
    }

    private HBox createProfileRow(String label, String value) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        Label l = new Label(label + ":");
        l.getStyleClass().add("label-form-field");
        l.setStyle("-fx-min-width: 100;");
        Label v = new Label(value);
        v.getStyleClass().add("label-form-field");
        row.getChildren().addAll(l, v);
        return row;
    }

    private void showSecurityDialog() {
        ToastNotification.info("Security settings are managed by your administrator");
    }

    private void exportTableToCsv(List<?> items, String filename) {
        if (!PermissionGuard.executeIfPermitted(Permission.CREDENTIALS_EXPORT, "export data to CSV", () -> {})) return;

        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle("Export to CSV");
        fileChooser.setInitialFileName(filename + ".csv");
        fileChooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        java.io.File file = fileChooser.showSaveDialog(contentArea.getScene().getWindow());
        if (file == null) return;

        try (java.io.PrintWriter writer = new java.io.PrintWriter(file)) {
            if (!items.isEmpty() && items.get(0) instanceof Server) {
                writer.println("Name,Instance ID,State,Type,Zone,Public IP,Private IP");
                for (Object item : items) {
                    Server s = (Server) item;
                    writer.println(String.join(",",
                        csvQuote(s.getDisplayName()),
                        csvQuote(s.getId()),
                        csvQuote(s.getInstanceState() != null ? s.getInstanceState().name() : ""),
                        csvQuote(s.getInstanceType() != null ? s.getInstanceType() : ""),
                        csvQuote(s.getAvailabilityZone() != null ? s.getAvailabilityZone() : ""),
                        csvQuote(s.getPrimaryPublicIp() != null ? s.getPrimaryPublicIp() : ""),
                        csvQuote(s.getPrimaryPrivateIp() != null ? s.getPrimaryPrivateIp() : "")
                    ));
                }
            } else if (!items.isEmpty() && items.get(0) instanceof IpAllocation) {
                writer.println("Public IP,Private IP,Allocation ID,Instance,PTR Record,RBL Status");
                for (Object item : items) {
                    IpAllocation ip = (IpAllocation) item;
                    writer.println(String.join(",",
                        csvQuote(ip.getPublicIp()),
                        csvQuote(ip.getPrivateIp()),
                        csvQuote(ip.getAllocationId()),
                        csvQuote(ip.getInstanceName() != null ? ip.getInstanceName() : ""),
                        csvQuote(ip.getReverseDnsRecord() != null ? ip.getReverseDnsRecord() : ""),
                        csvQuote(ip.isRblClean() ? "Clean" : (ip.getRblStatus() != null ? ip.getRblStatus() : ""))
                    ));
                }
            }
            ToastNotification.success("Exported " + items.size() + " rows to " + file.getName());
        } catch (Exception ex) {
            ToastNotification.error("Export failed: " + ex.getMessage());
        }
    }

    private String csvQuote(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private void showActivationCodeDialog(String username, String code) {
        javafx.scene.control.Dialog<Void> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Activation Code Generated");
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox content = new VBox(14);
        content.setPadding(new Insets(20));
        content.setPrefWidth(500);

        Label title = new Label("Activation Code for " + username);
        title.getStyleClass().add("label-subtitle");

        Label instructions = new Label("Send this code along with the username and password to the operator.\nThe code expires in 7 days and can only be used once.");
        instructions.setWrapText(true);
        instructions.getStyleClass().add("label-form-field");

        javafx.scene.control.TextArea codeArea = new javafx.scene.control.TextArea(code);
        codeArea.setEditable(false);
        codeArea.setWrapText(true);
        codeArea.setPrefRowCount(4);
        codeArea.setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; -fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-background-color: " + AppTheme.bgSecondary() + ";");

        Button copyBtn = new Button("Copy to Clipboard");
        copyBtn.getStyleClass().addAll("button", "button-primary");
        copyBtn.setOnAction(e -> {
            javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(code);
            clipboard.setContent(cc);
            ToastNotification.success("Activation code copied to clipboard");
        });

        content.getChildren().addAll(title, instructions, codeArea, copyBtn);

        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        dialog.getDialogPane().getStyleClass().add("bg-surface");
        dialog.showAndWait();
    }
}
