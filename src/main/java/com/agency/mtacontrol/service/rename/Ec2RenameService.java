package com.agency.mtacontrol.service.rename;

import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.CreateTagsRequest;
import software.amazon.awssdk.services.ec2.model.Tag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * EC2 implementation of {@link RenameService}.
 *
 * Both regular EC2 instances and Spot Fleet child instances share this code path —
 * a Spot Fleet child is just an EC2 instance whose ID starts with {@code i-} and
 * carries an {@code aws:ec2spot:fleet-request-id} tag.
 *
 * Rename = {@code CreateTags} on the {@code Name} tag. AWS allows up to 20 resource
 * IDs per call, but each one needs its own Name value, so we group by name when the
 * same value applies to many instances and otherwise fan out one call per id (still
 * cheaper than serial because we run them on the supplied executor).
 */
public class Ec2RenameService implements RenameService {

    private static final Logger log = LoggerFactory.getLogger(Ec2RenameService.class);

    private final Supplier<AWSClientFactory> clientFactorySupplier;
    private final Executor executor;

    public Ec2RenameService(Supplier<AWSClientFactory> clientFactorySupplier, Executor executor) {
        this.clientFactorySupplier = clientFactorySupplier;
        this.executor = executor;
    }

    @Override
    public String getResourceTypeLabel() {
        return "EC2 Instance";
    }

    @Override
    public CompletableFuture<RenameResult> rename(String resourceId, String newName) {
        return CompletableFuture.supplyAsync(() -> applyName(List.of(resourceId), newName)
                .stream().findFirst().orElseGet(() -> RenameResult.fail(resourceId, "", newName, "no result")),
                executor);
    }

    @Override
    public CompletableFuture<List<RenameResult>> renameBulk(Map<String, String> renames) {
        if (renames == null || renames.isEmpty()) {
            return CompletableFuture.completedFuture(List.of());
        }
        return CompletableFuture.supplyAsync(() -> {
            // Group by target name so we can batch ids with the same name into one CreateTags call.
            Map<String, List<String>> idsByName = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : renames.entrySet()) {
                idsByName.computeIfAbsent(e.getValue(), k -> new ArrayList<>()).add(e.getKey());
            }
            List<RenameResult> all = new ArrayList<>(renames.size());
            for (Map.Entry<String, List<String>> g : idsByName.entrySet()) {
                all.addAll(applyName(g.getValue(), g.getKey()));
            }
            return all;
        }, executor);
    }

    /**
     * Apply {@code newName} to all ids, batched in groups of 20 (the AWS CreateTags limit).
     */
    private List<RenameResult> applyName(List<String> ids, String newName) {
        List<RenameResult> results = new ArrayList<>(ids.size());
        Tag nameTag = Tag.builder().key("Name").value(newName).build();

        try (Ec2Client ec2 = clientFactorySupplier.get().createEc2Client()) {
            for (int i = 0; i < ids.size(); i += 20) {
                List<String> batch = ids.subList(i, Math.min(i + 20, ids.size()));
                try {
                    ec2.createTags(CreateTagsRequest.builder()
                            .resources(batch)
                            .tags(nameTag)
                            .build());
                    for (String id : batch) {
                        results.add(RenameResult.ok(id, "", newName));
                    }
                } catch (Exception ex) {
                    log.warn("CreateTags failed for batch of {} (target name='{}'): {}", batch.size(), newName, ex.getMessage());
                    for (String id : batch) {
                        results.add(RenameResult.fail(id, "", newName, ex.getMessage()));
                    }
                }
            }
        } catch (Exception ex) {
            log.error("Failed to open EC2 client for rename", ex);
            for (String id : ids) {
                results.add(RenameResult.fail(id, "", newName, ex.getMessage()));
            }
        }
        return results;
    }
}
