# AWS Setup Guide — MTA Control Center Team Sync

## Prerequisites
- AWS account with admin access
- AWS CLI configured (optional, for CLI commands below)

---

## Step 1: Create S3 Bucket

### Via Console
1. Go to **S3 > Create Bucket**
2. Bucket name: `mta-control-vault` (or your choice)
3. Region: choose closest to your team (e.g. `eu-west-1`)
4. **Block Public Access**: Keep ALL checked (block everything)
5. **Bucket Versioning**: Enable
6. **Default encryption**: SSE-S3 (AES-256)
7. Click **Create Bucket**

### Via CLI
```bash
BUCKET_NAME="mta-control-vault"
REGION="eu-west-1"

# Create bucket
aws s3api create-bucket \
  --bucket $BUCKET_NAME \
  --region $REGION \
  --create-bucket-configuration LocationConstraint=$REGION

# Enable versioning (recover from accidental overwrites)
aws s3api put-bucket-versioning \
  --bucket $BUCKET_NAME \
  --versioning-configuration Status=Enabled

# Enable default encryption
aws s3api put-bucket-encryption \
  --bucket $BUCKET_NAME \
  --server-side-encryption-configuration '{
    "Rules": [{"ApplyServerSideEncryptionByDefault": {"SSEAlgorithm": "AES256"}}]
  }'

# Block all public access
aws s3api put-public-access-block \
  --bucket $BUCKET_NAME \
  --public-access-block-configuration \
    BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
```

---

## Step 2: Apply Bucket Policy (server-side enforcement)

This policy enforces HTTPS and encryption at the **bucket level**, regardless of who accesses it.

### Via Console
1. Go to **S3 > mta-control-vault > Permissions > Bucket Policy**
2. Paste the policy below (replace `mta-control-vault` with your bucket name)

### Policy: `s3-bucket-policy.json`
```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Sid": "DenyUnencryptedUploads",
      "Effect": "Deny",
      "Principal": "*",
      "Action": "s3:PutObject",
      "Resource": "arn:aws:s3:::mta-control-vault/*",
      "Condition": {
        "StringNotEquals": {
          "s3:x-amz-server-side-encryption": "AES256"
        }
      }
    },
    {
      "Sid": "DenyHTTP",
      "Effect": "Deny",
      "Principal": "*",
      "Action": "s3:*",
      "Resource": [
        "arn:aws:s3:::mta-control-vault",
        "arn:aws:s3:::mta-control-vault/*"
      ],
      "Condition": {
        "Bool": {
          "aws:SecureTransport": "false"
        }
      }
    },
    {
      "Sid": "DenyDelete",
      "Effect": "Deny",
      "Principal": "*",
      "Action": [
        "s3:DeleteObject",
        "s3:DeleteObjectVersion",
        "s3:DeleteBucket"
      ],
      "Resource": [
        "arn:aws:s3:::mta-control-vault",
        "arn:aws:s3:::mta-control-vault/*"
      ]
    }
  ]
}
```

### Via CLI
```bash
aws s3api put-bucket-policy \
  --bucket $BUCKET_NAME \
  --policy file://s3-bucket-policy.json
```

---

## Step 3: Create IAM User for Team Sync

### Via Console
1. Go to **IAM > Users > Create User**
2. User name: `mta-team-sync`
3. **Do NOT** enable console access
4. Click **Next**

### Via CLI
```bash
aws iam create-user --user-name mta-team-sync
```

---

## Step 4: Attach IAM Policy to User

This is the policy that goes on the **IAM user** — scoped to the teams/ prefix only.

### Policy: `iam-user-policy.json`

**With IP restriction** (recommended if your team has static IPs):
```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Sid": "AllowTeamSyncOperations",
      "Effect": "Allow",
      "Action": [
        "s3:GetObject",
        "s3:PutObject",
        "s3:HeadObject",
        "s3:ListBucket",
        "s3:HeadBucket"
      ],
      "Resource": [
        "arn:aws:s3:::mta-control-vault",
        "arn:aws:s3:::mta-control-vault/teams/*"
      ],
      "Condition": {
        "IpAddress": {
          "aws:SourceIp": [
            "YOUR_OFFICE_IP/32",
            "YOUR_VPN_CIDR/24"
          ]
        }
      }
    }
  ]
}
```

**Without IP restriction** (for remote/dynamic IP teams):
```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Sid": "AllowTeamSyncOperations",
      "Effect": "Allow",
      "Action": [
        "s3:GetObject",
        "s3:PutObject",
        "s3:HeadObject",
        "s3:ListBucket",
        "s3:HeadBucket"
      ],
      "Resource": [
        "arn:aws:s3:::mta-control-vault",
        "arn:aws:s3:::mta-control-vault/teams/*"
      ]
    }
  ]
}
```

### Via Console
1. Go to **IAM > Users > mta-team-sync > Permissions > Add Permissions**
2. Choose **Attach policies directly > Create policy**
3. Switch to **JSON** tab, paste the policy above
4. Name: `MTA-TeamSync-S3Access`
5. Attach to user

### Via CLI
```bash
# Create the policy
aws iam create-policy \
  --policy-name MTA-TeamSync-S3Access \
  --policy-document file://iam-user-policy.json

# Attach to user (replace ACCOUNT_ID)
aws iam attach-user-policy \
  --user-name mta-team-sync \
  --policy-arn arn:aws:iam::ACCOUNT_ID:policy/MTA-TeamSync-S3Access
```

---

## Step 5: Generate Access Keys

### Via Console
1. Go to **IAM > Users > mta-team-sync > Security Credentials**
2. Click **Create Access Key**
3. Select **Application running outside AWS**
4. Save the **Access Key ID** and **Secret Access Key**

### Via CLI
```bash
aws iam create-access-key --user-name mta-team-sync
```

**Save both values** — you'll enter them in the app's Team Sync setup dialog.

---

## Step 6: Configure in App

1. Open MTA Control Center
2. Go to **Settings > Team Sync > Set Up**
3. Enter:
   - **Bucket**: `mta-control-vault`
   - **Region**: `eu-west-1` (your bucket's region)
   - **Access Key ID**: from Step 5
   - **Secret Access Key**: from Step 5
4. Click **Test Connection** > **Initialize & Push**
5. Click **Generate Join Code** — share with team members

---

## Security Summary

| Layer | Where | What it does |
|-------|-------|-------------|
| **Bucket: Block Public Access** | S3 settings | No public access ever |
| **Bucket: Versioning** | S3 settings | Recover from bad overwrites |
| **Bucket: Default SSE** | S3 settings | Encrypt at rest by default |
| **Bucket Policy: Deny HTTP** | Bucket policy | HTTPS only |
| **Bucket Policy: Deny Unencrypted** | Bucket policy | SSE-AES256 required on upload |
| **Bucket Policy: Deny Delete** | Bucket policy | No one can delete objects |
| **IAM Policy: S3 Only** | IAM user policy | No EC2/IAM/Route53 access |
| **IAM Policy: Prefix Scoped** | IAM user policy | Only `teams/*` prefix |
| **IAM Policy: IP Restrict** | IAM user policy | Optional IP whitelist |
| **App: AES-256-GCM** | Client-side | Files encrypted before upload |
| **App: ETag Locking** | Client-side | Conflict detection |
| **App: SSE Header** | Client-side | Sends encryption header on every PUT |

---

## Optional: Key Rotation

To rotate the sync IAM keys:

```bash
# Create new key
aws iam create-access-key --user-name mta-team-sync

# Update in app: Settings > Team Sync (update config)
# Generate new join code for future team members

# Delete old key
aws iam delete-access-key --user-name mta-team-sync --access-key-id OLD_KEY_ID
```

---

## Cost Estimate

| Resource | Usage | Monthly Cost |
|----------|-------|-------------|
| S3 Storage | ~10 KB (vault + users + metadata) | ~$0.00 |
| S3 PUT requests | ~3000/month (saves + polls) | ~$0.02 |
| S3 HEAD requests | ~90,000/month (polling at 45s, 5 users) | ~$0.04 |
| S3 GET requests | ~3000/month (pulls on change) | ~$0.01 |
| **Total** | | **~$0.07/month** |
