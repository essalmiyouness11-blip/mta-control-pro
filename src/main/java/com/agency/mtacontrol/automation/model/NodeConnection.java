package com.agency.mtacontrol.automation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Represents a connection between two workflow nodes.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class NodeConnection {

    private String fromNodeId;
    private String fromPort;
    private String toNodeId;
    private String toPort;

    public NodeConnection() {
    }

    public NodeConnection(String fromNodeId, String fromPort, String toNodeId, String toPort) {
        this.fromNodeId = fromNodeId;
        this.fromPort = fromPort;
        this.toNodeId = toNodeId;
        this.toPort = toPort;
    }

    public String getFromNodeId() {
        return fromNodeId;
    }

    public void setFromNodeId(String fromNodeId) {
        this.fromNodeId = fromNodeId;
    }

    public String getFromPort() {
        return fromPort;
    }

    public void setFromPort(String fromPort) {
        this.fromPort = fromPort;
    }

    public String getToNodeId() {
        return toNodeId;
    }

    public void setToNodeId(String toNodeId) {
        this.toNodeId = toNodeId;
    }

    public String getToPort() {
        return toPort;
    }

    public void setToPort(String toPort) {
        this.toPort = toPort;
    }

    @Override
    public String toString() {
        return String.format("%s.%s -> %s.%s", fromNodeId, fromPort, toNodeId, toPort);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        NodeConnection that = (NodeConnection) o;

        if (!fromNodeId.equals(that.fromNodeId)) return false;
        if (!fromPort.equals(that.fromPort)) return false;
        if (!toNodeId.equals(that.toNodeId)) return false;
        return toPort.equals(that.toPort);
    }

    @Override
    public int hashCode() {
        int result = fromNodeId.hashCode();
        result = 31 * result + fromPort.hashCode();
        result = 31 * result + toNodeId.hashCode();
        result = 31 * result + toPort.hashCode();
        return result;
    }
}
