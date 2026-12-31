package io.reliefmesh.harness;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.hub.core.StoredRecord;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.ReliefRecord;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Judges a run as it happens. After every step, no hub may lose what it had or drop a change it
 * acknowledged, and no hub may think a record is held everywhere before it is.
 */
public final class Checker {

    private final List<HubNode> hubs;
    private final List<PhoneNode> phones;
    private final PhysicalClock time;
    private final Set<ReplicaId> region;
    // What each hub held at the last check, and how many of its acknowledged changes were checked.
    private final Map<String, Map<RecordId, ReliefRecord>> seen = new HashMap<>();
    private final Map<String, Integer> checkedAcknowledged = new HashMap<>();
    // Positions already found held everywhere stay so, because no hub may lose anything.
    private final Map<String, Long> heldChecked = new HashMap<>();
    private int checks;

    public Checker(List<HubNode> hubs, List<PhoneNode> phones, PhysicalClock time) {
        this.hubs = List.copyOf(hubs);
        this.phones = List.copyOf(phones);
        this.time = Objects.requireNonNull(time, "time");
        this.region = this.hubs.stream().map(HubNode::id).collect(Collectors.toSet());
    }

    /** Checks what must hold at every moment. A crashed hub's disk is checked too. */
    public void afterStep() {
        Map<String, Map<RecordId, ReliefRecord>> now = new HashMap<>();
        for (HubNode hub : hubs) {
            now.put(hub.name(), byId(hub.stored()));
        }
        for (HubNode hub : hubs) {
            nothingLost(hub, now.get(hub.name()));
            acknowledgedKept(hub, now.get(hub.name()));
            if (hub.isUp()) {
                nothingHeldEverywhereTooSoon(hub, now);
            }
        }
        seen.putAll(now);
        checks++;
    }

    /** Checks that, once faults are repaired and all synced, all agree and nothing waits. */
    public void converged() {
        List<ReliefRecord> expected = hubs.getFirst().records();
        for (HubNode hub : hubs) {
            if (!hub.records().equals(expected)) {
                fail(hub.name() + " holds other records than " + hubs.getFirst().name());
            }
        }
        for (PhoneNode phone : phones) {
            if (phone.device().pendingChanges() > 0) {
                fail(phone.name() + " still has " + phone.device().pendingChanges() + " changes to send");
            }
            if (!phone.device().records().equals(expected)) {
                fail(phone.name() + " holds other records than the hubs");
            }
        }
    }

    /** Returns how many steps were checked. */
    public int checks() {
        return checks;
    }

    // A record may only grow: merging in what the hub had before must change nothing.
    private void nothingLost(HubNode hub, Map<RecordId, ReliefRecord> now) {
        seen.getOrDefault(hub.name(), Map.of()).forEach((id, before) -> {
            ReliefRecord current = now.get(id);
            if (current == null) {
                fail(hub.name() + " lost record " + id);
            } else if (current != before && !current.merge(before).equals(current)) {
                fail(hub.name() + " lost part of record " + id + ": it had " + before + ", now " + current);
            }
        });
    }

    // Records only grow, so each acknowledged change needs checking once.
    private void acknowledgedKept(HubNode hub, Map<RecordId, ReliefRecord> now) {
        List<ReliefRecord> acknowledged = hub.acknowledged();
        for (int i = checkedAcknowledged.getOrDefault(hub.name(), 0); i < acknowledged.size(); i++) {
            ReliefRecord change = acknowledged.get(i);
            ReliefRecord current = now.get(change.id());
            if (current == null || !current.merge(change).equals(current)) {
                fail(hub.name() + " acknowledged a change it does not hold: " + change);
            }
        }
        checkedAcknowledged.put(hub.name(), acknowledged.size());
    }

    // Each record up to the position the hub thinks all hold must be at every hub, as is or newer.
    private void nothingHeldEverywhereTooSoon(HubNode hub, Map<String, Map<RecordId, ReliefRecord>> now) {
        long held = hub.sync().heldEverywhere(region);
        long checked = heldChecked.getOrDefault(hub.name(), 0L);
        if (held <= checked) {
            return;
        }
        for (StoredRecord stored : hub.storedAfter(checked)) {
            if (stored.position() > held) {
                break;
            }
            for (HubNode other : hubs) {
                ReliefRecord there = now.get(other.name()).get(stored.record().id());
                if (there == null || !there.merge(stored.record()).equals(there)) {
                    fail(hub.name() + " thinks every hub holds " + stored.record().id() + " at position "
                            + stored.position() + ", but " + other.name() + " does not");
                }
            }
        }
        heldChecked.put(hub.name(), held);
    }

    private void fail(String message) {
        throw new InvariantViolation("at " + time.currentTimeMillis() + ": " + message);
    }

    private static Map<RecordId, ReliefRecord> byId(List<StoredRecord> records) {
        Map<RecordId, ReliefRecord> byId = new HashMap<>();
        records.forEach(stored -> byId.put(stored.record().id(), stored.record()));
        return byId;
    }
}
