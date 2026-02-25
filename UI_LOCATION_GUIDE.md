# IP Management Tools - Location Guide

## Where to Find the New Features

### Application Navigation

```
┌─────────────────────────────────────────────────────────────────┐
│  MTA Control Center                    [Start AWS Session ▼]    │  ← Top Bar
├─────────────────────────────────────────────────────────────────┤
│                                                                  │
│  ┌──────────────┐                                               │
│  │              │                                               │
│  │ EC2          │                                               │
│  │ ┌──────────┐ │                                               │
│  │ │Dashboard │ │                                               │
│  │ │Instances │ │                                               │
│  │ │ElasticIPs│ │                                               │
│  │ └──────────┘ │                                               │
│  │              │                                               │
│  │ Network      │                                               │
│  │ ┌──────────┐ │                                               │
│  │ │DNS Mgmt  │ │                                               │
│  │ └──────────┘ │                                               │
│  │              │                                               │
│  │ Operations   │                                               │
│  │ ┌──────────┐ │   ┌────────────────────────────────────┐    │
│  │ │Bulk Ops  │ │◄─▶│                                    │    │
│  │ └──────────┘ │   │  Bulk Operations                   │    │
│  │  ← Click     │   │                                    │    │
│  │              │   │  ┌──────────────────────────────┐  │    │
│  │              │   │  │ Task Groups                  │  │    │
│  │              │   │  │ ┌──────────────────────────┐ │  │    │
│  │              │   │  │ │ ☐ NEXT_Servers          │ │  │    │
│  │              │   │  │ │ ☐ GRIT_Servers          │ │  │    │
│  │              │   │  │ │ ☐ REST_Servers          │ │  │    │
│  │              │   │  │ └──────────────────────────┘ │  │    │
│  │              │   │  └──────────────────────────────┘  │    │
│  │              │   │                                    │    │
│  │              │   │  ┌──────────────────────────────┐  │    │
│  │              │   │  │ Available Operations         │  │    │
│  │              │   │  │ [IP Renewal (Full Cycle)]   │  │    │
│  │              │   │  │ [Allocate New IPs]          │  │    │
│  │              │   │  │ [Update DNS Records]        │  │    │
│  │              │   │  │ [Configure Reverse DNS]     │  │    │
│  │              │   │  └──────────────────────────────┘  │    │
│  │              │   │                                    │    │
│  │              │   │  ┌──────────────────────────────┐  │    │
│  │              │   │  │ 🆕 IP Management Tools ⭐    │  │    │
│  │              │   │  │                              │  │    │
│  │              │   │  │ [📋 Bulk IP Management]     │◄─┼─── Opens Dialog 1
│  │              │   │  │                              │  │    │
│  │              │   │  │ [🗑️ IP Cleanup]              │◄─┼─── Opens Dialog 2
│  │              │   │  │                              │  │    │
│  │              │   │  │ [🔄 Instance IP Migration]   │◄─┼─── Opens Dialog 3
│  │              │   │  │                              │  │    │
│  │              │   │  │ [🌐 PTR Management]          │◄─┼─── Opens Dialog 4
│  │              │   │  │                              │  │    │
│  │              │   │  └──────────────────────────────┘  │    │
│  └──────────────┘   └────────────────────────────────────┘    │
│  Left Sidebar        Main Content Area                        │
└─────────────────────────────────────────────────────────────────┘
```

---

## Button Details

### Location
- **Section:** Bulk Operations page
- **Card Title:** "IP Management Tools"
- **Position:** Below "Available Operations" section

### The 4 Buttons

#### 1. 📋 Bulk IP Management
- **Icon:** Tasks icon (FontAwesome)
- **Color:** Blue (button-primary)
- **Width:** 250px
- **Opens:** BulkIPManagementDialog
- **Features:**
  - Reset PTR Records
  - Disassociate IPs
  - Release IPs (with/without RDNS)
  - Filter by PTR

#### 2. 🗑️ IP Cleanup
- **Icon:** Trash icon (FontAwesome)
- **Color:** Orange (button-warning)
- **Width:** 250px
- **Opens:** IPCleanupDialog
- **Features:**
  - Scan for orphaned IPs
  - Cleanup with dry-run mode
  - PTR pattern cleanup
  - Whitelist protection

#### 3. 🔄 Instance IP Migration
- **Icon:** Exchange icon (FontAwesome)
- **Color:** Blue (button-primary)
- **Width:** 250px
- **Opens:** InstanceIPMigrationDialog
- **Features:**
  - Analyze feasibility
  - Migrate all/specific IPs
  - PTR preservation

#### 4. 🌐 PTR Management
- **Icon:** Network icon (FontAwesome)
- **Color:** Blue (button-primary)
- **Width:** 250px
- **Opens:** PTRManagementDialog
- **Features:**
  - Analyze PTR records
  - Set/Reset PTR
  - Generate patterns
  - Validate & export

---

## Visual Style

### Card Styling
```
┌─────────────────────────────────────┐
│ IP Management Tools           [Card Header]
├─────────────────────────────────────┤
│                               [Card Content]
│  ┌────────────────────────────┐
│  │ 📋 Bulk IP Management      │ ← 250px wide, blue
│  └────────────────────────────┘
│
│  ┌────────────────────────────┐
│  │ 🗑️ IP Cleanup               │ ← 250px wide, orange
│  └────────────────────────────┘
│
│  ┌────────────────────────────┐
│  │ 🔄 Instance IP Migration   │ ← 250px wide, blue
│  └────────────────────────────┘
│
│  ┌────────────────────────────┐
│  │ 🌐 PTR Management          │ ← 250px wide, blue
│  └────────────────────────────┘
│
└─────────────────────────────────────┘
```

### Color Scheme
- **Primary Blue:** Standard operations (Bulk Management, Migration, PTR)
- **Warning Orange:** Destructive operations (Cleanup)
- Matches existing application theme

---

## User Flow

### Step-by-Step Access

1. **Launch Application**
   ```bash
   mvn javafx:run
   ```

2. **Login**
   - Enter credentials
   - Click Login

3. **Start AWS Session**
   - Click "Start AWS Session" button in top bar
   - Enter MFA token
   - Wait for session confirmation

4. **Navigate to Bulk Operations**
   - Click "Bulk Operations" in left sidebar
   - Page loads with Task Groups and Available Operations

5. **Scroll Down**
   - Scroll to see "IP Management Tools" section
   - All 4 buttons are visible

6. **Click Any Button**
   - Button click checks AWS session
   - If session active: Dialog opens
   - If no session: Warning alert appears

7. **Use Dialog**
   - Fill in required information
   - Execute operation
   - View results
   - Close dialog

8. **Return to Main View**
   - Dialog closes
   - Back to Bulk Operations page
   - Can open another dialog or navigate elsewhere

---

## Session Validation Flow

```
User clicks button
    │
    ▼
┌───────────────────────────┐
│ Check AWS session active? │
└───────────────────────────┘
    │
    ├─── YES ──────────────────┐
    │                          │
    │                          ▼
    │              ┌──────────────────────┐
    │              │ Create AWSClientFactory│
    │              └──────────────────────┘
    │                          │
    │                          ▼
    │              ┌──────────────────────┐
    │              │ Open Dialog          │
    │              └──────────────────────┘
    │                          │
    │                          ▼
    │              ┌──────────────────────┐
    │              │ User performs operations│
    │              └──────────────────────┘
    │
    └─── NO ───────────────────┐
                               │
                               ▼
                  ┌──────────────────────┐
                  │ Show Warning Alert   │
                  │ "AWS Session Required"│
                  └──────────────────────┘
                               │
                               ▼
                  ┌──────────────────────┐
                  │ User must start AWS  │
                  │ session first        │
                  └──────────────────────┘
```

---

## Alert Examples

### Warning Alert (No AWS Session)
```
┌────────────────────────────────────┐
│ ⚠️  AWS Session Required            │
├────────────────────────────────────┤
│ No Active AWS Session              │
│                                    │
│ Please start an AWS session to    │
│ use IP management tools.           │
│                                    │
│                           [   OK  ]│
└────────────────────────────────────┘
```

### Error Alert (Dialog Open Failed)
```
┌────────────────────────────────────┐
│ ❌ Error                            │
├────────────────────────────────────┤
│ Failed to open Bulk IP Management  │
│                                    │
│ [Detailed error message here]     │
│                                    │
│                           [   OK  ]│
└────────────────────────────────────┘
```

---

## Tips for Users

### 🔑 Always Start AWS Session First
Before using IP management tools, ensure you have an active AWS session. Click "Start AWS Session" in the top bar.

### 🔄 Session Expires
AWS sessions have a timeout (configured duration). If your session expires, you'll see a warning when clicking buttons. Simply start a new session.

### 🎯 Quick Access
Bookmark the "Bulk Operations" page in your workflow if you use IP management tools frequently.

### 📊 Multiple Operations
You can open a dialog, perform operations, close it, and immediately open another dialog. No need to refresh or navigate away.

### ⚠️ IP Cleanup Warning
The IP Cleanup button is orange to indicate destructive operations. Always use dry-run mode first!

---

## Keyboard Navigation

While the dialogs are open:
- **Tab:** Navigate between fields
- **Enter:** Click focused button (except in text areas)
- **Escape:** Close dialog (same as clicking Close button)
- **Shift+Tab:** Navigate backwards

---

## Mobile/Responsive (Future)
The buttons are part of a VBox with 12px spacing, so they stack vertically nicely. If the application is made responsive in the future, these buttons will naturally stack for smaller screens.

---

## Customization Notes

If you want to customize the appearance:

### Change Button Width
```java
bulkIpMgmtBtn.setPrefWidth(300); // Change from 250 to 300
```

### Change Button Colors
```java
// Make all buttons primary (blue)
ipCleanupBtn.getStyleClass().addAll("button", "button-primary");

// Or make one stand out more
ipCleanupBtn.getStyleClass().addAll("button", "button-danger");
```

### Add More Buttons
Simply add more buttons to `ipMgmtContent`:
```java
Button newToolBtn = new Button("New Tool");
newToolBtn.getStyleClass().addAll("button", "button-primary");
newToolBtn.setPrefWidth(250);
newToolBtn.setOnAction(e -> showNewTool());
ipMgmtContent.getChildren().add(newToolBtn);
```

### Change Card Title
```java
Label ipMgmtTitle = new Label("Advanced IP Tools"); // Instead of "IP Management Tools"
```

---

## Conclusion

The IP Management Tools are easily accessible from the Bulk Operations page. The four buttons provide quick access to powerful IP management capabilities, all integrated seamlessly into the existing application UI.

**Location:** Bulk Operations → Scroll Down → IP Management Tools Section ✨
