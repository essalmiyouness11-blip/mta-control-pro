package com.agency.mtacontrol.service.operation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Singleton registry of all {@link Operation} implementations. Decouples
 * dialogs/callers from concrete operation classes — instead of
 * {@code new BulkIpManagementOperation(workflow, variant)}, callers use
 * {@code OperationRegistry.get("bulk-ip-reset-ptr")}.
 *
 * <h2>Why this exists</h2>
 * Before the registry, every dialog that launched an operation hard-coded
 * the construction of the specific {@code Operation} subclass. This meant:
 * <ul>
 *   <li>Adding a new operation required editing the calling dialog</li>
 *   <li>No central inventory of available operations</li>
 *   <li>No way to discover operations by category for menus/palettes</li>
 * </ul>
 *
 * <h2>Usage</h2>
 * <pre>
 * // Registration (at app startup or lazily):
 * OperationRegistry.instance().register("ip-allocate",
 *     () -> new ElasticIpAllocateOperation(service));
 *
 * // Lookup + launch:
 * Operation op = OperationRegistry.instance().create("ip-allocate");
 * OperationLaunchSupport.launch(ownerNode, op, input);
 * </pre>
 *
 * <h2>Thread safety</h2>
 * Registration is expected at startup on the FX thread. Lookups are
 * safe from any thread (the map is read-only after startup).
 */
public final class OperationRegistry {

    private static final Logger log = LoggerFactory.getLogger(OperationRegistry.class);
    private static final OperationRegistry INSTANCE = new OperationRegistry();

    /**
     * Factory that creates a fresh operation instance. Each invocation must
     * return a new instance — operations are not reusable across runs.
     */
    @FunctionalInterface
    public interface OperationFactory<I, O> {
        Operation<I, O> create();
    }

    /** Registration entry: factory + metadata for discovery. */
    private record Entry(String id, String category, OperationFactory<?, ?> factory) {}

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    private OperationRegistry() {}

    public static OperationRegistry instance() { return INSTANCE; }

    // ==================== Registration ====================

    /**
     * Register an operation factory under a unique ID. The category is read
     * from the operation's metadata on first creation — but since we want
     * discovery without creating instances, callers provide it explicitly.
     */
    public <I, O> void register(String id, String category, OperationFactory<I, O> factory) {
        if (id == null || factory == null) return;
        entries.put(id, new Entry(id, category != null ? category : "general", factory));
        log.debug("Registered operation: {} (category={})", id, category);
    }

    /** Convenience: register with category auto-detected from metadata. */
    public <I, O> void register(String id, OperationFactory<I, O> factory) {
        // Create a throwaway instance to read category from metadata.
        // This is cheap — operations are lightweight value objects at construction.
        try {
            Operation<I, O> probe = factory.create();
            String category = probe.getMetadata() != null ? probe.getMetadata().getCategory() : "general";
            register(id, category, factory);
        } catch (Exception e) {
            register(id, "general", factory);
        }
    }

    // ==================== Lookup ====================

    /** Create a fresh operation instance by ID. Returns null if not registered. */
    @SuppressWarnings("unchecked")
    public <I, O> Operation<I, O> create(String id) {
        Entry entry = entries.get(id);
        if (entry == null) {
            log.warn("Operation not found in registry: {}", id);
            return null;
        }
        return (Operation<I, O>) entry.factory.create();
    }

    /** Check if an operation is registered. */
    public boolean has(String id) {
        return entries.containsKey(id);
    }

    /** List all registered operation IDs. */
    public List<String> listAll() {
        return List.copyOf(entries.keySet());
    }

    /** List operation IDs filtered by category. */
    public List<String> listByCategory(String category) {
        if (category == null) return listAll();
        return entries.values().stream()
                .filter(e -> category.equalsIgnoreCase(e.category))
                .map(Entry::id)
                .collect(Collectors.toList());
    }

    /** Get the category for a registered operation. */
    public String getCategory(String id) {
        Entry entry = entries.get(id);
        return entry != null ? entry.category : null;
    }

    /** Number of registered operations. */
    public int size() {
        return entries.size();
    }

    /** Clear all registrations (for testing). */
    public void clear() {
        entries.clear();
    }
}
