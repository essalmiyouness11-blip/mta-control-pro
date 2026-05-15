package com.agency.mtacontrol.model;

import java.time.LocalDateTime;

/**
 * Represents an AWS EC2 Spot Instance Request.
 */
public class SpotInstance {
    private String spotInstanceRequestId;
    private String instanceId;
    private String instanceType;
    private String state; // open, active, closed, cancelled, failed
    private String status; // pending-evaluation, pending-fulfillment, fulfilled, request-canceled-and-instance-running
    private String spotPrice;
    private String maxPrice;
    private LocalDateTime createTime;
    private LocalDateTime validUntil;
    private String productDescription; // Linux/UNIX, Windows
    private String interruptionBehavior; // hibernate, stop, terminate
    private String requestType; // one-time, persistent
    private String availabilityZone;
    private String amiId;
    private String vpcId;
    private String subnetId;
    private String statusMessage;
    /** Human-readable reason AWS returned for the underlying instance's
     *  termination (populated post-fetch for closed sir- rows). Surfaces in
     *  the spot table's Status column tooltip so users can see "why did it die"
     *  without leaving the app. */
    private String terminationReason;

    public SpotInstance() {
    }

    // Getters and Setters

    public String getSpotInstanceRequestId() {
        return spotInstanceRequestId;
    }

    public void setSpotInstanceRequestId(String spotInstanceRequestId) {
        this.spotInstanceRequestId = spotInstanceRequestId;
    }

    public String getInstanceId() {
        return instanceId;
    }

    public void setInstanceId(String instanceId) {
        this.instanceId = instanceId;
    }

    public String getInstanceType() {
        return instanceType;
    }

    public void setInstanceType(String instanceType) {
        this.instanceType = instanceType;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getSpotPrice() {
        return spotPrice;
    }

    public void setSpotPrice(String spotPrice) {
        this.spotPrice = spotPrice;
    }

    public String getMaxPrice() {
        return maxPrice;
    }

    public void setMaxPrice(String maxPrice) {
        this.maxPrice = maxPrice;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public LocalDateTime getValidUntil() {
        return validUntil;
    }

    public void setValidUntil(LocalDateTime validUntil) {
        this.validUntil = validUntil;
    }

    public String getProductDescription() {
        return productDescription;
    }

    public void setProductDescription(String productDescription) {
        this.productDescription = productDescription;
    }

    public String getInterruptionBehavior() {
        return interruptionBehavior;
    }

    public void setInterruptionBehavior(String interruptionBehavior) {
        this.interruptionBehavior = interruptionBehavior;
    }

    public String getRequestType() {
        return requestType;
    }

    public void setRequestType(String requestType) {
        this.requestType = requestType;
    }

    public String getAvailabilityZone() {
        return availabilityZone;
    }

    public void setAvailabilityZone(String availabilityZone) {
        this.availabilityZone = availabilityZone;
    }

    public String getAmiId() {
        return amiId;
    }

    public void setAmiId(String amiId) {
        this.amiId = amiId;
    }

    public String getVpcId() {
        return vpcId;
    }

    public void setVpcId(String vpcId) {
        this.vpcId = vpcId;
    }

    public String getSubnetId() {
        return subnetId;
    }

    public void setSubnetId(String subnetId) {
        this.subnetId = subnetId;
    }

    public String getStatusMessage() {
        return statusMessage;
    }

    public void setStatusMessage(String statusMessage) {
        this.statusMessage = statusMessage;
    }

    public String getTerminationReason() { return terminationReason; }
    public void setTerminationReason(String r) { this.terminationReason = r; }

    @Override
    public String toString() {
        return "SpotInstance{" +
                "requestId='" + spotInstanceRequestId + '\'' +
                ", instanceId='" + instanceId + '\'' +
                ", type='" + instanceType + '\'' +
                ", state='" + state + '\'' +
                '}';
    }
}
