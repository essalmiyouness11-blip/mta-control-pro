# AWS IAM Setup Guide for MTA Control Center

## Overview
This guide explains how to set up the necessary IAM permissions for the MTA Control Center to manage EC2 Spot Fleet instances.

## Security Restrictions

The policy includes the following security controls:

### 1. Instance Type Restrictions
Only the following instance types are allowed:
- **t2 family**: `t2.micro`, `t2.small`, `t2.medium`
- **t3 family**: `t3.micro`, `t3.small`, `t3.medium`
- **t3a family**: `t3a.micro`, `t3a.small`, `t3a.medium`

These are cost-effective, general-purpose instance types suitable for most workloads.

### 2. Spot Fleet Capacity Limits
- **Maximum instances per request**: 10
- This prevents accidentally launching large numbers of instances

### 3. IAM Role Restrictions
- PassRole permission is restricted to roles matching pattern: `aws-ec2-spot-fleet-*`
- Can only pass roles to the Spot Fleet service (`spotfleet.amazonaws.com`)

## Required IAM Roles

### 1. User/Application Role
This is the role used by the MTA Control Center application.

**To create:**
1. Go to IAM Console → Policies → Create Policy
2. Paste the contents of `aws-iam-policy.json`
3. Name it: `MTAControlCenterPolicy`
4. Attach this policy to your IAM user or application role

### 2. Spot Fleet Service Role
This role is used by AWS Spot Fleet to launch and manage instances on your behalf.

**To create:**

#### Option A: Using AWS Console
1. Go to IAM Console → Roles → Create Role
2. Select "AWS Service" as trusted entity
3. Choose "EC2" service
4. Select "EC2 - Spot Fleet Tagging" use case
5. Name the role: `aws-ec2-spot-fleet-tagging-role`
6. Copy the ARN (e.g., `arn:aws:iam::123456789012:role/aws-ec2-spot-fleet-tagging-role`)

#### Option B: Using AWS CLI
```bash
# Create trust policy file
cat > spot-fleet-trust-policy.json <<'EOF'
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Principal": {
        "Service": "spotfleet.amazonaws.com"
      },
      "Action": "sts:AssumeRole"
    }
  ]
}
EOF

# Create the role
aws iam create-role \
  --role-name aws-ec2-spot-fleet-tagging-role \
  --assume-role-policy-document file://spot-fleet-trust-policy.json

# Attach AWS managed policy
aws iam attach-role-policy \
  --role-name aws-ec2-spot-fleet-tagging-role \
  --policy-arn arn:aws:iam::aws:policy/service-role/AmazonEC2SpotFleetTaggingRole

# Get the role ARN
aws iam get-role --role-name aws-ec2-spot-fleet-tagging-role --query 'Role.Arn' --output text
```

## Policy Breakdown

### Permissions Included

#### Read-Only Operations (No Restrictions)
- **CloudShell**: Full access to AWS CloudShell
- **EC2 Describe**: View instances, VPCs, subnets, security groups, AMIs, etc.
- **Spot Fleet Describe**: View spot fleet requests, spot instances, pricing history
- **IAM List/Get**: View IAM roles (needed for fleet role selection)

#### Spot Fleet Management (With Restrictions)
- **Request Spot Fleet**: Create new spot fleet requests
  - ✅ Limited to approved instance types
  - ✅ Limited to max 10 instances per request
- **Cancel Spot Fleet**: Cancel fleet requests and terminate instances
- **Modify Spot Fleet**: Adjust fleet capacity
- **Spot Instance Requests**: Create/cancel individual spot requests (legacy)

#### EC2 Instance Management (With Restrictions)
- **Start/Stop/Reboot/Terminate**: Manage instance lifecycle
  - ✅ Limited to approved instance types only
- **Modify Attributes**: Change instance settings

#### Elastic IP & Network Management (No Restrictions)
- Allocate, release, associate, disassociate Elastic IPs
- Assign/unassign private IPs
- Create/delete tags

#### IAM PassRole (Restricted)
- Pass Spot Fleet service role to Spot Fleet
  - ✅ Only roles matching pattern: `aws-ec2-spot-fleet-*`
  - ✅ Only to `spotfleet.amazonaws.com` service

## Configuration in Application

When requesting a Spot Fleet in the application:

1. **Step 1**: Set the number of instances (1-10)
2. **Step 2**: Select an AMI from your account
3. **Step 3**: Configure network settings
4. **Step 4**: Choose instance type from allowed types
5. **Step 5**: Enter IAM Fleet Role ARN
   - Format: `arn:aws:iam::123456789012:role/aws-ec2-spot-fleet-tagging-role`
   - Replace `123456789012` with your AWS account ID

## Cost Control Recommendations

### 1. Set Appropriate Max Spot Price
- Check current spot prices: EC2 Console → Spot Requests → Pricing History
- Set max price slightly above current spot price
- Example: If current price is $0.012/hr, set max to $0.015/hr

### 2. Use Smallest Instance Types First
- Start with `t3.micro` or `t3a.micro` for testing
- Scale up only if needed for workload

### 3. Monitor Spend
- Enable AWS Budgets to track spot instance costs
- Set up billing alarms

### 4. Use One-Time Requests (Default)
- Fleet terminates when cancelled
- For persistent workloads, use "maintain" type carefully

## Troubleshooting

### Error: "UnauthorizedOperation: You are not authorized to perform this operation"
- Verify the policy is attached to your user/role
- Check instance type matches allowed types
- Verify capacity is ≤ 10 instances

### Error: "IAM Fleet Role is required"
- Create the Spot Fleet service role (see above)
- Ensure role name starts with `aws-ec2-spot-fleet-`
- Copy full ARN into the application

### Error: "Invalid IAM Instance Profile"
- Role must have trust relationship with `spotfleet.amazonaws.com`
- Attach `AmazonEC2SpotFleetTaggingRole` managed policy

### Spot Request Stays in "pending-evaluation"
- Check spot price history - your max price may be too low
- Try different availability zone with better capacity
- Consider different instance type

## Security Best Practices

1. **Least Privilege**: Only grant permissions actually needed
2. **Instance Type Restrictions**: Prevent accidental large instance launches
3. **Capacity Limits**: Cap maximum instances per request
4. **Role Naming Convention**: Use consistent naming for fleet roles
5. **Tag Resources**: Tag all spot instances for cost tracking
6. **Regular Audits**: Review CloudTrail logs for unauthorized actions
7. **MFA Protection**: Enable MFA for IAM users with these permissions

## Additional Resources

- [AWS Spot Fleet Documentation](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/spot-fleet.html)
- [Spot Instance Pricing](https://aws.amazon.com/ec2/spot/pricing/)
- [IAM Policies for EC2](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/security-iam.html)
- [Spot Fleet Prerequisites](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/spot-fleet-requests.html#spot-fleet-prerequisites)
