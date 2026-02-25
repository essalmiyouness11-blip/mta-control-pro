#!/bin/bash

# Script to create AWS Spot Fleet IAM Role
# This role is required for EC2 Spot Fleet to launch and manage instances

set -e

ROLE_NAME="aws-ec2-spot-fleet-tagging-role"
POLICY_ARN="arn:aws:iam::aws:policy/service-role/AmazonEC2SpotFleetTaggingRole"

echo "=========================================="
echo "AWS Spot Fleet IAM Role Setup"
echo "=========================================="
echo ""

# Check if AWS CLI is installed
if ! command -v aws &> /dev/null; then
    echo "Error: AWS CLI is not installed"
    echo "Please install it: https://aws.amazon.com/cli/"
    exit 1
fi

# Check if AWS credentials are configured
if ! aws sts get-caller-identity &> /dev/null; then
    echo "Error: AWS credentials are not configured"
    echo "Please run: aws configure"
    exit 1
fi

# Get AWS account ID
ACCOUNT_ID=$(aws sts get-caller-identity --query Account --output text)
echo "AWS Account ID: $ACCOUNT_ID"
echo ""

# Check if role already exists
if aws iam get-role --role-name "$ROLE_NAME" &> /dev/null; then
    echo "✓ Role '$ROLE_NAME' already exists"
    ROLE_ARN=$(aws iam get-role --role-name "$ROLE_NAME" --query 'Role.Arn' --output text)
    echo "✓ Role ARN: $ROLE_ARN"
    echo ""
    echo "You can use this ARN in the MTA Control Center Spot Fleet request dialog."
    exit 0
fi

echo "Creating Spot Fleet IAM Role..."
echo ""

# Create trust policy
TRUST_POLICY=$(cat <<'EOF'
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
)

# Create the role
echo "1. Creating IAM role: $ROLE_NAME"
aws iam create-role \
  --role-name "$ROLE_NAME" \
  --assume-role-policy-document "$TRUST_POLICY" \
  --description "Service role for EC2 Spot Fleet to launch and tag instances" \
  > /dev/null

echo "✓ Role created"

# Attach the AWS managed policy
echo "2. Attaching policy: $POLICY_ARN"
aws iam attach-role-policy \
  --role-name "$ROLE_NAME" \
  --policy-arn "$POLICY_ARN"

echo "✓ Policy attached"
echo ""

# Get the role ARN
ROLE_ARN=$(aws iam get-role --role-name "$ROLE_NAME" --query 'Role.Arn' --output text)

echo "=========================================="
echo "SUCCESS!"
echo "=========================================="
echo ""
echo "Spot Fleet IAM Role created successfully:"
echo ""
echo "  Role Name: $ROLE_NAME"
echo "  Role ARN:  $ROLE_ARN"
echo ""
echo "=========================================="
echo "Next Steps:"
echo "=========================================="
echo ""
echo "1. Copy the Role ARN above"
echo "2. In MTA Control Center, when requesting Spot Fleet:"
echo "   - Go to Step 5 (Configuration)"
echo "   - Paste the ARN into 'IAM Fleet Role' field"
echo "3. Complete the Spot Fleet request"
echo ""
echo "NOTE: Save this ARN for future use!"
echo ""
