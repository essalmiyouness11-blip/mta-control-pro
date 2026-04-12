package com.agency.mtacontrol.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service for managing user preferences including table layouts, theme settings,
 * favorites, and notification configurations.
 *
 * Preferences are persisted to JSON files in the application data directory.
 */
public class UserPreferencesService {
    private static final Logger log = LoggerFactory.getLogger(UserPreferencesService.class);
    private static final String PREFERENCES_FILE = "user-preferences.json";

    private static UserPreferencesService instance;
    private final Path dataDirectory;
    private final ObjectMapper objectMapper;
    private UserPreferences preferences;

    // Listeners for preference changes - using CopyOnWriteArrayList for thread-safe iteration
    private final List<Runnable> darkModeListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final Map<String, List<Runnable>> tableLayoutListeners = new ConcurrentHashMap<>();

    private UserPreferencesService(Path dataDirectory) {
        this.dataDirectory = dataDirectory;
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
        this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
        loadPreferences();
    }

    public static synchronized UserPreferencesService getInstance() {
        return instance;
    }

    public static synchronized void initialize(Path dataDirectory) {
        if (instance == null) {
            instance = new UserPreferencesService(dataDirectory);
        }
    }

    // ==================== Dark Mode ====================

    public boolean isDarkModeEnabled() {
        return preferences.darkModeEnabled;
    }

    public void setDarkModeEnabled(boolean enabled) {
        if (preferences.darkModeEnabled != enabled) {
            preferences.darkModeEnabled = enabled;
            savePreferences();
            notifyDarkModeListeners();
        }
    }

    // ==================== Welcome Tour ====================

    public boolean isWelcomeTourCompleted() {
        return preferences.welcomeTourCompleted;
    }

    public void setWelcomeTourCompleted(boolean completed) {
        if (preferences.welcomeTourCompleted != completed) {
            preferences.welcomeTourCompleted = completed;
            savePreferences();
        }
    }

    // ==================== Density Mode ====================

    public String getDensityMode() {
        return preferences.densityMode != null ? preferences.densityMode : "comfortable";
    }

    public void setDensityMode(String mode) {
        if (mode == null) mode = "comfortable";
        if (!mode.equals(preferences.densityMode)) {
            preferences.densityMode = mode;
            savePreferences();
            notifyDensityModeListeners();
        }
    }

    // ==================== High Contrast Mode ====================

    public boolean isHighContrastEnabled() {
        return preferences.highContrastEnabled;
    }

    public void setHighContrastEnabled(boolean enabled) {
        if (preferences.highContrastEnabled != enabled) {
            preferences.highContrastEnabled = enabled;
            savePreferences();
        }
    }

    // ==================== Notification Sounds ====================

    public boolean isNotificationSoundsEnabled() {
        return preferences.notificationSoundsEnabled;
    }

    public void setNotificationSoundsEnabled(boolean enabled) {
        if (preferences.notificationSoundsEnabled != enabled) {
            preferences.notificationSoundsEnabled = enabled;
            savePreferences();
        }
    }

    // ==================== Dashboard Widget Visibility ====================

    /** Defaults to true when the widget has never been toggled before. */
    public boolean isDashboardWidgetVisible(String widgetKey) {
        if (preferences.dashboardWidgets == null) return true;
        return preferences.dashboardWidgets.getOrDefault(widgetKey, true);
    }

    public void setDashboardWidgetVisible(String widgetKey, boolean visible) {
        if (preferences.dashboardWidgets == null) {
            preferences.dashboardWidgets = new java.util.HashMap<>();
        }
        preferences.dashboardWidgets.put(widgetKey, visible);
        savePreferences();
        dashboardWidgetListeners.forEach(Runnable::run);
    }

    private final List<Runnable> dashboardWidgetListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    public void addDashboardWidgetListener(Runnable listener) {
        dashboardWidgetListeners.add(listener);
    }

    // ==================== Activity Center (Pattern 3) ====================

    public String getActivityCenterDock() {
        return preferences.activityCenterDock != null ? preferences.activityCenterDock : "BOTTOM";
    }

    public void setActivityCenterDock(String dock) {
        if (dock == null) dock = "BOTTOM";
        if (!dock.equals(preferences.activityCenterDock)) {
            preferences.activityCenterDock = dock;
            savePreferences();
        }
    }

    public boolean isActivityCenterCollapsed() {
        return preferences.activityCenterCollapsed;
    }

    public void setActivityCenterCollapsed(boolean collapsed) {
        if (preferences.activityCenterCollapsed != collapsed) {
            preferences.activityCenterCollapsed = collapsed;
            savePreferences();
        }
    }

    public String getActivityCenterActiveTab() {
        return preferences.activityCenterActiveTab != null ? preferences.activityCenterActiveTab : "active";
    }

    public void setActivityCenterActiveTab(String tab) {
        if (tab == null) tab = "active";
        if (!tab.equals(preferences.activityCenterActiveTab)) {
            preferences.activityCenterActiveTab = tab;
            savePreferences();
        }
    }

    private final List<Runnable> densityModeListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    public void addDensityModeListener(Runnable listener) {
        densityModeListeners.add(listener);
    }

    private void notifyDensityModeListeners() {
        densityModeListeners.forEach(Runnable::run);
    }

    public void addDarkModeListener(Runnable listener) {
        darkModeListeners.add(listener);
    }

    public void removeDarkModeListener(Runnable listener) {
        darkModeListeners.remove(listener);
    }

    private void notifyDarkModeListeners() {
        darkModeListeners.forEach(Runnable::run);
    }

    // ==================== Table Column Settings ====================

    public List<String> getColumnOrder(String tableId) {
        return preferences.tableColumnOrder.getOrDefault(tableId, Collections.emptyList());
    }

    public void setColumnOrder(String tableId, List<String> columnOrder) {
        preferences.tableColumnOrder.put(tableId, new ArrayList<>(columnOrder));
        savePreferences();
        notifyTableLayoutListeners(tableId);
    }

    public Set<String> getHiddenColumns(String tableId) {
        return preferences.tableColumnVisibility.getOrDefault(tableId, Collections.emptySet());
    }

    public void setHiddenColumns(String tableId, Set<String> hiddenColumns) {
        preferences.tableColumnVisibility.put(tableId, new HashSet<>(hiddenColumns));
        savePreferences();
        notifyTableLayoutListeners(tableId);
    }

    public void toggleColumnVisibility(String tableId, String columnId) {
        Set<String> hidden = preferences.tableColumnVisibility
                .computeIfAbsent(tableId, k -> new HashSet<>());
        if (hidden.contains(columnId)) {
            hidden.remove(columnId);
        } else {
            hidden.add(columnId);
        }
        savePreferences();
        notifyTableLayoutListeners(tableId);
    }

    public Map<String, Double> getColumnWidths(String tableId) {
        return preferences.tableColumnWidths.getOrDefault(tableId, Collections.emptyMap());
    }

    public void setColumnWidth(String tableId, String columnId, double width) {
        preferences.tableColumnWidths
                .computeIfAbsent(tableId, k -> new HashMap<>())
                .put(columnId, width);
        savePreferences();
    }

    public void addTableLayoutListener(String tableId, Runnable listener) {
        tableLayoutListeners.computeIfAbsent(tableId, k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(listener);
    }

    public void removeTableLayoutListener(String tableId, Runnable listener) {
        List<Runnable> listeners = tableLayoutListeners.get(tableId);
        if (listeners != null) {
            listeners.remove(listener);
        }
    }

    private void notifyTableLayoutListeners(String tableId) {
        List<Runnable> listeners = tableLayoutListeners.get(tableId);
        if (listeners != null) {
            listeners.forEach(Runnable::run);
        }
    }

    // ==================== Favorites ====================

    public Set<String> getFavoriteInstances() {
        return new HashSet<>(preferences.favoriteInstances);
    }

    public boolean isFavorite(String instanceId) {
        return preferences.favoriteInstances.contains(instanceId);
    }

    public void addFavorite(String instanceId) {
        if (preferences.favoriteInstances.add(instanceId)) {
            savePreferences();
        }
    }

    public void removeFavorite(String instanceId) {
        if (preferences.favoriteInstances.remove(instanceId)) {
            savePreferences();
        }
    }

    public void toggleFavorite(String instanceId) {
        if (preferences.favoriteInstances.contains(instanceId)) {
            preferences.favoriteInstances.remove(instanceId);
        } else {
            preferences.favoriteInstances.add(instanceId);
        }
        savePreferences();
    }

    // ==================== Recent Operations ====================

    public List<RecentOperation> getRecentOperations() {
        return new ArrayList<>(preferences.recentOperations);
    }

    public void addRecentOperation(String name, String type, String status, LocalDateTime timestamp) {
        RecentOperation op = new RecentOperation(name, type, status, timestamp);
        preferences.recentOperations.add(0, op);

        // Keep only last 20
        while (preferences.recentOperations.size() > 20) {
            preferences.recentOperations.remove(preferences.recentOperations.size() - 1);
        }
        savePreferences();
    }

    // ==================== Filter Presets ====================

    public Map<String, FilterPreset> getFilterPresets() {
        return new HashMap<>(preferences.filterPresets);
    }

    public FilterPreset getFilterPreset(String name) {
        return preferences.filterPresets.get(name);
    }

    public void saveFilterPreset(String name, FilterPreset preset) {
        preferences.filterPresets.put(name, preset);
        savePreferences();
    }

    public void deleteFilterPreset(String name) {
        preferences.filterPresets.remove(name);
        savePreferences();
    }

    // ==================== Notification Settings ====================

    public NotificationSettings getNotificationSettings() {
        return preferences.notificationSettings;
    }

    public void setNotificationSettings(NotificationSettings settings) {
        preferences.notificationSettings = settings;
        savePreferences();
    }

    public boolean isDesktopNotificationsEnabled() {
        return preferences.notificationSettings.desktopEnabled;
    }

    public void setDesktopNotificationsEnabled(boolean enabled) {
        preferences.notificationSettings.desktopEnabled = enabled;
        savePreferences();
    }

    public boolean isEmailAlertsEnabled() {
        return preferences.notificationSettings.emailEnabled;
    }

    public void setEmailAlertsEnabled(boolean enabled) {
        preferences.notificationSettings.emailEnabled = enabled;
        savePreferences();
    }

    // ==================== Persistence ====================

    private void loadPreferences() {
        Path prefsFile = dataDirectory.resolve(PREFERENCES_FILE);
        if (Files.exists(prefsFile)) {
            try {
                preferences = objectMapper.readValue(prefsFile.toFile(), UserPreferences.class);
                if (preferences == null) {
                    preferences = new UserPreferences();
                }
                log.info("Loaded user preferences from {}", prefsFile);
            } catch (Exception e) {
                log.error("Failed to load preferences, using defaults", e);
                preferences = new UserPreferences();
            }
        } else {
            preferences = new UserPreferences();
            log.info("No preferences file found, using defaults");
        }
    }

    private synchronized void savePreferences() {
        Path prefsFile = dataDirectory.resolve(PREFERENCES_FILE);
        try {
            Files.createDirectories(dataDirectory);
            objectMapper.writeValue(prefsFile.toFile(), preferences);
        } catch (IOException e) {
            log.error("Failed to save preferences", e);
        }
    }

    public void resetToDefaults() {
        preferences = new UserPreferences();
        savePreferences();
        notifyDarkModeListeners();
    }

    // ==================== Data Classes ====================

    private static class UserPreferences {
        boolean darkModeEnabled = false;
        boolean welcomeTourCompleted = false;
        String densityMode = "comfortable"; // comfortable | compact | dense
        boolean highContrastEnabled = false;
        boolean notificationSoundsEnabled = true;
        java.util.Map<String, Boolean> dashboardWidgets = new java.util.HashMap<>();
        String activityCenterDock = "BOTTOM"; // BOTTOM | RIGHT | FLOATING | HIDDEN
        boolean activityCenterCollapsed = false;
        String activityCenterActiveTab = "active"; // active | history | alerts
        Map<String, List<String>> tableColumnOrder = new HashMap<>();
        Map<String, Set<String>> tableColumnVisibility = new HashMap<>();
        Map<String, Map<String, Double>> tableColumnWidths = new HashMap<>();
        Set<String> favoriteInstances = new HashSet<>();
        List<RecentOperation> recentOperations = new ArrayList<>();
        Map<String, FilterPreset> filterPresets = new HashMap<>();
        NotificationSettings notificationSettings = new NotificationSettings();
    }

    public static class RecentOperation {
        public final String name;
        public final String type;
        public final String status;
        public final String timestamp;

        public RecentOperation(String name, String type, String status, LocalDateTime timestamp) {
            this.name = name;
            this.type = type;
            this.status = status;
            this.timestamp = timestamp != null ? timestamp.toString() : LocalDateTime.now().toString();
        }
    }

    public static class FilterPreset {
        public String name;
        public Set<String> regions = new HashSet<>();
        public String ptrStatus; // "all", "has_ptr", "no_ptr", "invalid_ptr"
        public Integer minAgeDays;
        public Integer maxAgeDays;
        public String blacklistStatus; // "all", "clean", "blacklisted"
        public String associationStatus; // "all", "associated", "unassociated"
        public String instanceState; // "all", "running", "stopped"
        public String searchText;

        public FilterPreset() {}

        public FilterPreset(String name) {
            this.name = name;
        }
    }

    public static class NotificationSettings {
        public boolean desktopEnabled = true;
        public boolean emailEnabled = false;
        public String smtpHost = "";
        public int smtpPort = 587;
        public String smtpUsername = "";
        public String smtpPassword = "";
        public String emailFrom = "";
        public String emailTo = "";
        public boolean notifyOnSuccess = true;
        public boolean notifyOnFailure = true;
        public boolean notifyOnWarning = false;
    }
}
