# Instance Management — Add / Delete / Update Feature Plan

## Overview
Add full CRUD for 3 provider types: AWS EC2 (On-Demand + Spot), Azure VMs (Standard), Manual Servers (already partial).
All dialogs extend `BaseDialog` and reuse existing CSS classes (`.settings-card`, `.button-primary`, etc.).

---

## Phase 1 — Model & Config Updates

### 1A. Extend `ServerCreationConfig.java`
- Add AWS Spot fields: `purchaseType` (enum: ON_DEMAND, SPOT), `spotMaxPrice` (String, optional)
- Add `instanceCount` (int, default 1)
- Add Azure-specific: `osDiskType` (Standard_LRS, Premium_LRS), `imageReference` (publisher/offer/sku)
- Update `validate()` for new fields

### 1B. Add `launchInstances()` to `EC2InstanceService.java`
- New method: `launchInstances(ServerCreationConfig config) → OperationResult`
- Builds `RunInstancesRequest` with:
  - AMI, instance type, key pair, security group, subnet
  - `InstanceMarketOptionsRequest` for Spot (with `SpotMarketOptions.maxPrice`)
  - Min/MaxCount from `instanceCount`
  - Tags (Name tag + user custom tags)
- Returns `OperationResult.success(message, instanceId)`

---

## Phase 2 — Launch EC2 Instance Dialog

### New file: `LaunchEC2InstanceDialog.java` (extends `BaseDialog<ServerCreationConfig>`)

**Layout** (matches existing dialog patterns):
```
┌─ Header ─────────────────────────────────────────────────┐
│  [ROCKET icon]  Launch EC2 Instance                       │
│  Create On-Demand or Spot instances                       │
├─ Content (ScrollPane) ───────────────────────────────────┤
│                                                           │
│  ┌─ Instance Settings Card ─────────────────────────┐    │
│  │  Instance Name    [___________________________]   │    │
│  │  Instance Count   [_1_] (spinner 1-10)            │    │
│  │  Purchase Type    (●) On-Demand  (○) Spot         │    │
│  │  Spot Max Price   [$___/hr] (visible when Spot)   │    │
│  └──────────────────────────────────────────────────┘    │
│                                                           │
│  ┌─ Image & Type Card ──────────────────────────────┐    │
│  │  AMI ID           [ami-___________] [Browse▾]     │    │
│  │  Instance Type    [t3.medium ▾] (combo w/ groups) │    │
│  │  Architecture     [x86_64 ▾]                      │    │
│  └──────────────────────────────────────────────────┘    │
│                                                           │
│  ┌─ Network & Security Card ────────────────────────┐    │
│  │  Key Pair         [___________ ▾] (from AWS API)  │    │
│  │  Security Group   [___________ ▾] (from AWS API)  │    │
│  │  Subnet           [___________ ▾] (from AWS API)  │    │
│  │  ☑ Assign Public IP                               │    │
│  └──────────────────────────────────────────────────┘    │
│                                                           │
│  ┌─ Storage Card ───────────────────────────────────┐    │
│  │  Root Volume Size [_30_] GB                       │    │
│  │  Volume Type      [gp3 ▾]                         │    │
│  └──────────────────────────────────────────────────┘    │
│                                                           │
│  ┌─ Tags Card (collapsible) ────────────────────────┐    │
│  │  Key [________]  Value [________]  [+ Add]        │    │
│  └──────────────────────────────────────────────────┘    │
│                                                           │
├─ Footer ─────────────────────────────────────────────────┤
│                        [Cancel]  [Launch Instance(s)]     │
└──────────────────────────────────────────────────────────┘
```

**Key features:**
- Cards use `.settings-card` CSS class
- Combo boxes fetch live data from AWS API (key pairs, security groups, subnets) via background Task
- Instance type combo grouped by family (t3, m5, c5, r5...)
- Spot section toggles visibility when radio selected
- OK button uses `stylePrimaryButton()` with accent color
- Validation before submit (name, AMI, type required)

---

## Phase 3 — Create Azure VM Dialog

### New file: `CreateAzureVMDialog.java` (extends `BaseDialog<ServerCreationConfig>`)

**Layout:**
```
┌─ Header ─────────────────────────────────────────────────┐
│  [CLOUD icon]  Create Azure Virtual Machine               │
│  Deploy a Standard VM                                     │
├─ Content (ScrollPane) ───────────────────────────────────┤
│                                                           │
│  ┌─ Basic Settings Card ────────────────────────────┐    │
│  │  VM Name          [___________________________]   │    │
│  │  Resource Group   [___________ ▾] (from Azure)    │    │
│  │  Region           [___________ ▾]                 │    │
│  └──────────────────────────────────────────────────┘    │
│                                                           │
│  ┌─ Size & Image Card ──────────────────────────────┐    │
│  │  VM Size          [Standard_B2s ▾]                │    │
│  │  OS Image         [Ubuntu 22.04 LTS ▾]           │    │
│  │  OS Disk Type     [Premium SSD ▾]                 │    │
│  └──────────────────────────────────────────────────┘    │
│                                                           │
│  ┌─ Authentication Card ────────────────────────────┐    │
│  │  Admin Username   [___________________________]   │    │
│  │  Auth Type        (●) Password  (○) SSH Key       │    │
│  │  Password         [___________________________]   │    │
│  │  Confirm Password [___________________________]   │    │
│  └──────────────────────────────────────────────────┘    │
│                                                           │
├─ Footer ─────────────────────────────────────────────────┤
│                           [Cancel]  [Create VM]           │
└──────────────────────────────────────────────────────────┘
```

**Key features:**
- Fetches resource groups from Azure API
- VM sizes: Standard_B1s, B2s, B4ms, D2s_v3, D4s_v3, etc.
- OS images: Ubuntu 22.04, 24.04, Debian 12, CentOS Stream 9
- Auth toggle between Password and SSH public key (same pattern as AddManualServerDialog)

---

## Phase 4 — Enhance Manual Server Dialog

The existing `AddManualServerDialog` already supports Add/Edit. Enhancements:
- Add "Provider" display label showing "Manual" with icon
- No structural changes needed — it already works for Add/Edit/Delete

---

## Phase 5 — Wire Dialogs into MainController

### 5A. EC2 Instances View (`buildAwsInstancesView`)
- **Launch button** (already exists at line 3625, no handler): Wire `setOnAction` → open `LaunchEC2InstanceDialog` → on result, call `EC2InstanceService.launchInstances()` → refresh table
- **Terminate button** (already in context menu): Already works via `EC2InstanceService.terminateInstances()`
- **Add "Delete" toolbar button**: `createToolbarButton("Terminate", TRASH_ALT, "button-danger")`, wired to terminate with confirmation dialog

### 5B. Azure VMs View (`buildAzureVmsView`)
- **Add "Create VM" button**: `createToolbarButton("Create VM", PLUS, "button-accent")` → open `CreateAzureVMDialog` → on result, call `AzureCloudService.createServer()` → refresh table
- **Add "Delete VM" button**: `createToolbarButton("Delete", TRASH_ALT, "button-danger")` → confirmation → `AzureCloudService.deleteServer()` → refresh table

### 5C. Manual Servers View (`buildManualServersView`)
- Already has Add/Edit/Delete buttons wired to `AddManualServerDialog`
- No changes needed

---

## Phase 6 — Background Execution via OperationManager

All create/delete operations run in background threads with:
- `Operation` tracked in OperationManager (visible in Operation Center panel)
- Progress callbacks updating operation status
- Toast notifications on success/failure
- Table auto-refresh on completion

---

## Files to Create (2 new):
1. `src/main/java/com/agency/mtacontrol/ui/components/LaunchEC2InstanceDialog.java`
2. `src/main/java/com/agency/mtacontrol/ui/components/CreateAzureVMDialog.java`

## Files to Modify (3):
1. `ServerCreationConfig.java` — Add spot/count fields
2. `EC2InstanceService.java` — Add `launchInstances()` method
3. `MainController.java` — Wire dialog handlers for Launch/Create/Delete buttons

## CSS:
- No new CSS needed — reuse `.settings-card`, `.button-primary`, `.button-accent`, `.button-danger`, BaseDialog styling
