# AWS Configuration Files

This directory contains IAM policies and setup scripts for configuring AWS permissions for the MTA Control Center Spot Fleet functionality.

## Files Overview

### 📄 `aws-iam-policy.json`
**Purpose**: IAM policy to attach to your user or application role

**What it controls**:
- ✅ Spot Fleet management (request, cancel, modify)
- ✅ EC2 instance operations (start, stop, terminate)
- ✅ Elastic IP management
- ✅ Network configuration viewing
- ⚠️ **Security Restrictions**:
  - Only allows t2/t3/t3a micro/small/medium instance types
  - Limits to maximum 10 instances per Spot Fleet request
  - Restricts PassRole to Spot Fleet service only

**How to use**:
```bash
# Option 1: AWS Console
1. Go to IAM → Policies → Create Policy
2. Click "JSON" tab
3. Paste contents of aws-iam-policy.json
4. Name it: MTAControlCenterPolicy
5. Attach to your IAM user or role

# Option 2: AWS CLI
aws iam create-policy \
  --policy-name MTAControlCenterPolicy \
  --policy-document file://aws-iam-policy.json

# Attach to user
aws iam attach-user-policy \
  --user-name YOUR_USERNAME \
  --policy-arn arn:aws:iam::ACCOUNT_ID:policy/MTAControlCenterPolicy
```

---

### 📜 `create-spot-fleet-role.sh`
**Purpose**: Automated script to create the required Spot Fleet service role

**What it does**:
- Creates IAM role: `aws-ec2-spot-fleet-tagging-role`
- Configures trust relationship with `spotfleet.amazonaws.com`
- Attaches AWS managed policy: `AmazonEC2SpotFleetTaggingRole`
- Returns the Role ARN for use in the application

**How to use**:
```bash
# Make sure AWS CLI is configured
aws configure

# Run the script
./create-spot-fleet-role.sh

# Copy the Role ARN from output
# Example: arn:aws:iam::123456789012:role/aws-ec2-spot-fleet-tagging-role
```

**Output**: You'll get a Role ARN to use in Step 5 of the Spot Fleet request dialog.

---

### 📖 `AWS-SETUP.md`
**Purpose**: Comprehensive setup guide and documentation

**What it contains**:
- Detailed explanation of all permissions
- Security restrictions and best practices
- Step-by-step IAM role creation (manual and automated)
- Troubleshooting guide
- Cost control recommendations
- Configuration instructions for the application

**When to read**: Before setting up AWS permissions for the first time.

---

## Quick Start Guide

### Step 1: Create User/Application Policy
```bash
# Using AWS CLI
aws iam create-policy \
  --policy-name MTAControlCenterPolicy \
  --policy-document file://aws-iam-policy.json

# Attach to your IAM user (replace YOUR_USERNAME and ACCOUNT_ID)
aws iam attach-user-policy \
  --user-name YOUR_USERNAME \
  --policy-arn arn:aws:iam::ACCOUNT_ID:policy/MTAControlCenterPolicy
```

### Step 2: Create Spot Fleet Service Role
```bash
# Run the automated script
./create-spot-fleet-role.sh

# Save the ARN from output
# Example: arn:aws:iam::123456789012:role/aws-ec2-spot-fleet-tagging-role
```

### Step 3: Use in Application
1. Launch MTA Control Center
2. Connect to AWS
3. Go to AWS → Spot Instances → Request Spot Fleet
4. Complete the wizard:
   - **Step 1**: Set instance count (1-10)
   - **Step 2**: Select AMI
   - **Step 3**: Configure network
   - **Step 4**: Choose instance type (t2/t3/t3a only)
   - **Step 5**: Paste Spot Fleet Role ARN
5. Launch the fleet!

---

## Security Highlights

### ✅ What's Allowed
- Request Spot Fleets with approved instance types
- View all EC2 resources (instances, VPCs, AMIs, etc.)
- Manage instance lifecycle (start, stop, reboot, terminate)
- Manage Elastic IPs and network interfaces
- Cancel Spot Fleet requests (with automatic instance termination)

### ⛔ What's Restricted
- **Instance Types**: Only t2/t3/t3a micro/small/medium
- **Capacity**: Maximum 10 instances per request
- **IAM PassRole**: Only to Spot Fleet service with approved role names
- **No Database Access**: Cannot access RDS, DynamoDB, etc.
- **No S3 Access**: Cannot read/write S3 buckets

### 🔒 Best Practices Applied
1. **Least Privilege**: Minimal permissions needed for functionality
2. **Condition Keys**: Instance type and capacity restrictions enforced
3. **Service Boundaries**: PassRole limited to spotfleet.amazonaws.com
4. **Resource Restrictions**: Some actions limited to specific resource ARN patterns
5. **Read-Only by Default**: Write operations only where necessary

---

## Cost Control

### Instance Type Costs (us-east-1 approximate)
| Instance Type | On-Demand | Typical Spot | Savings |
|--------------|-----------|--------------|---------|
| t3.micro     | $0.0104/hr | $0.0031/hr  | 70%     |
| t3.small     | $0.0208/hr | $0.0062/hr  | 70%     |
| t3.medium    | $0.0416/hr | $0.0125/hr  | 70%     |
| t3a.micro    | $0.0094/hr | $0.0028/hr  | 70%     |
| t3a.small    | $0.0188/hr | $0.0056/hr  | 70%     |
| t3a.medium   | $0.0376/hr | $0.0113/hr  | 70%     |

### Cost Example
Running **10 × t3.medium** spot instances for **1 month**:
- On-Demand: 10 × $0.0416 × 730 hrs = **$303.68/month**
- Spot Price: 10 × $0.0125 × 730 hrs = **$91.25/month**
- **Savings: $212.43/month (70%)**

### Recommendations
1. Start with t3.micro for testing
2. Set max spot price 10-20% above current spot price
3. Use "one-time" request type (default)
4. Cancel fleets when not needed (auto-terminates instances)
5. Enable AWS Budgets and billing alarms

---

## Troubleshooting

### "UnauthorizedOperation" Error
**Cause**: Missing IAM permissions
**Fix**: Ensure `MTAControlCenterPolicy` is attached to your user/role

### "IAM Fleet Role is required"
**Cause**: Spot Fleet role not created
**Fix**: Run `./create-spot-fleet-role.sh`

### "Invalid instance type"
**Cause**: Trying to use non-allowed instance type
**Fix**: Use only t2/t3/t3a micro/small/medium types

### "Capacity exceeds limit"
**Cause**: Requesting more than 10 instances
**Fix**: Reduce instance count to 10 or less

### Spot Request in "pending-evaluation"
**Cause**: Max price too low or no capacity
**Fix**: Check spot price history, increase max price, or try different AZ

---

## Getting Help

- **AWS Documentation**: [Spot Fleet User Guide](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/spot-fleet.html)
- **Pricing**: [EC2 Spot Pricing](https://aws.amazon.com/ec2/spot/pricing/)
- **IAM Policies**: [IAM Best Practices](https://docs.aws.amazon.com/IAM/latest/UserGuide/best-practices.html)

---

## Summary

| File | Purpose | Usage |
|------|---------|-------|
| `aws-iam-policy.json` | User permissions | Attach to IAM user/role |
| `create-spot-fleet-role.sh` | Service role setup | Run once to create fleet role |
| `AWS-SETUP.md` | Detailed guide | Read for comprehensive setup |
| `AWS-README.md` | This file | Quick reference |

**Next Step**: Read `AWS-SETUP.md` for detailed setup instructions!
