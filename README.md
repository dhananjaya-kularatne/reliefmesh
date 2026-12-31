# ReliefMesh

[![CI](https://github.com/dhananjaya-kularatne/reliefmesh/actions/workflows/ci.yml/badge.svg?branch=dev)](https://github.com/dhananjaya-kularatne/reliefmesh/actions/workflows/ci.yml)

An offline-first backend for disaster relief coordination that keeps working when networks fail.

Volunteers record rescue requests, shelter status, supply needs and missing persons with no connectivity at all. Data syncs to district hubs whenever any connection is available, and hubs sync with each other when links between districts come back.

## Why

During Cyclone Ditwah (Sri Lanka, November 2025), power outages and communication breakdowns made coordination tools that assume constant connectivity fail exactly when they were needed most. ReliefMesh is designed for that situation: disconnection is the normal case, not an error.

## How it works

ReliefMesh treats data in two different ways.

| Kind of data | Examples | Approach |
|---|---|---|
| Mergeable | Reports, shelter details, notes, missing persons | Replicated with CRDTs. Every replica accepts writes while disconnected, and all replicas converge to the same state after syncing. |
| Scarce resources | Boats, ambulances, limited supply stock | Must never be allocated twice or beyond what exists. Connected hubs allocate through a Raft-replicated service. A disconnected hub allocates only from its own pre-assigned quota, so the global total can never be exceeded. |

## Modules

| Module | Purpose |
|---|---|
| `crdt` | CRDT library: hybrid logical clock, version vectors, registers, counters, sets, maps, delta-state |
| `model` | Relief records shared by devices and hubs: IDs, kinds and mergeable fields |
| `sync` | Delta sync protocol: batching, compression, resumable transfers, priority ordering, idempotency |
| `sync-grpc` | The sync protocol on the network: Protobuf messages and the gRPC service shared by hubs and devices |
| `hub-core` | Hub logic in plain Java: merging, syncing and hub-to-hub anti-entropy |
| `hub` | District hub service: Spring Boot, PostgreSQL, gRPC |
| `sdk` | Client SDK: local SQLite store, offline queue, sync client |
| `simulator` | Simulates thousands of volunteer devices going offline and online |
| `raft` | Raft consensus: leader election, log replication, persistence, snapshots |
| `allocation` | Resource allocation on Raft, with escrow quotas for disconnected hubs |
| `sms` | SMS gateway for structured text reports such as `RESCUE 4 KADUWELA ROOF` |
| `harness` | Deterministic simulation, fault injection and correctness checkers |

## Building

Requirements: Java 21 or newer, and Docker running for the hub's tests, which start PostgreSQL in a container. Maven does not need to be installed; the included wrapper downloads the correct version.

```sh
./mvnw verify
```

On Windows Command Prompt or PowerShell, use `mvnw.cmd verify`.

Randomized tests use a new seed on every run. A failing case reports its seed, and running the build with `-Dreliefmesh.seed=<seed>` replays exactly that case.

The harness's disaster stories run 10 seeds each in a normal build. To run more, for example 100:

```sh
./mvnw -pl harness -am install -DskipTests
./mvnw -pl harness test -Dtest=DisasterScenariosTest -Dreliefmesh.scenario.cases=100
```

CI runs them with 100 seeds on every change and 1000 every night.

## Running the simulator

`./mvnw package` also builds the simulator as a runnable jar. Without `--hub` it runs against the hub logic in memory:

```sh
java -jar simulator/target/simulator-*-exec.jar --phones 1000 --minutes 120 --seed 1
```

To run it against the real hub, start PostgreSQL in Docker, then the hub, then the simulator with the hub's address:

```sh
docker run -d --name reliefmesh-db -p 5432:5432 \
  -e POSTGRES_DB=reliefmesh -e POSTGRES_USER=reliefmesh -e POSTGRES_PASSWORD=reliefmesh postgres:18-alpine

RELIEFMESH_HUB_ID=hub-local SPRING_DATASOURCE_PASSWORD=reliefmesh java -jar hub/target/hub-*.jar

java -jar simulator/target/simulator-*-exec.jar --phones 1000 --minutes 120 --hub localhost:9090
```

With `--districts` the simulator runs several districts in a line, each with its own hub in memory. The links between neighbouring hubs go down and come back, and the hubs catch up with each other whenever a link is up:

```sh
java -jar simulator/target/simulator-*-exec.jar --districts 3 --phones 300 --minutes 120 --seed 1
```

The report has two parts. The first is what the phones did, and whether every phone ended with exactly the hub's records; the same seed always gives the same numbers. The second is how the hub coped: how many calls it answered, how many failed, and how long they took.

```
1,000 phones, 120 simulated minutes, against the hub at localhost:9090
  Records created      2,109
  Changes made         6,168
  Syncs                13,815 (0 failed)
  Records at the hub   2,109
  Largest outbox       10
  Time with signal     36%
  Every phone matches the hub: yes

Hub calls  31,908 in 218.1 s, 146 a second (0 failed)
Call time  median 384.2 ms, 95% under 5923.8 ms, slowest 15850.0 ms
```

## Running hubs together

Each hub pulls from the neighbour hubs listed as its peers. Every hub needs its own ID and its own database. For example, two hubs on one machine, with the second PostgreSQL on port 5433:

```sh
RELIEFMESH_HUB_ID=hub-colombo SPRING_DATASOURCE_PASSWORD=reliefmesh \
RELIEFMESH_HUB_PEERS_0_ID=hub-gampaha RELIEFMESH_HUB_PEERS_0_ADDRESS=localhost:9091 \
RELIEFMESH_HUB_REGION=hub-colombo,hub-gampaha \
java -jar hub/target/hub-*.jar

RELIEFMESH_HUB_ID=hub-gampaha SPRING_GRPC_SERVER_PORT=9091 \
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5433/reliefmesh SPRING_DATASOURCE_PASSWORD=reliefmesh \
RELIEFMESH_HUB_PEERS_0_ID=hub-colombo RELIEFMESH_HUB_PEERS_0_ADDRESS=localhost:9090 \
RELIEFMESH_HUB_REGION=hub-colombo,hub-gampaha \
java -jar hub/target/hub-*.jar
```

| Setting | Meaning |
|---|---|
| `RELIEFMESH_HUB_PEERS_<n>_ID`, `RELIEFMESH_HUB_PEERS_<n>_ADDRESS` | A neighbour hub's ID and gRPC address. |
| `RELIEFMESH_HUB_PEERSYNCINTERVAL` | How often to pull from the peers, `30s` by default. |
| `RELIEFMESH_HUB_REGION` | Every hub that shares records with this one, this hub included. Optional; see below. |

When a field is cleared, the record keeps a tombstone, a note of when it was cleared, so that an older write arriving later cannot bring the value back. With a region set, a hub removes a record's tombstones once every hub in the region holds the record and it has not changed at this hub for 60 days. Without a region, tombstones are kept forever.

The record then remembers only the newest tombstone it lost. A change from a phone that is older than that, to a field the record no longer has, is ignored, because it could be the old value coming back. In practice this means a change that reaches a hub more than about two months after it was made may be dropped. Phones that have not finished a pull for 30 days, or that move to another hub, download everything again, so they never keep showing a value that was cleared while they were away.

## Status

Early development. Working so far:

- **CRDT library.** A hybrid logical clock, version vectors, grow-only and up-down counters, a last-writer-wins register and map, and an add-wins observed-remove set. Every type is tested against the merge laws and for convergence across replicas exchanging changes over an unreliable network.
- **Relief records.** Rescue requests, shelter status, supply needs and missing persons, with validated fields that merge field by field.
- **District hub.** A Spring Boot service that stores records in PostgreSQL and serves devices over gRPC. Devices push their changes and pull everything that changed since their last sync.
- **Client SDK.** Keeps records in SQLite on the device, so volunteers can create and change them with no connection. Changes wait in an outbox and are sent the next time the device reaches a hub; a dropped connection loses nothing.
- **Sync on poor connections.** Rescue requests and missing persons travel before other records in both directions, so a short signal is spent on them first. Messages are compressed with gzip, about five times smaller for typical records. On a weak link the device retries with smaller batches instead of failing, and an interrupted sync resumes where it stopped.
- **Hub-to-hub sync.** Hubs pull from their neighbours over gRPC, each keeping its place per neighbour, so changes travel from district to district as links come back. Records that change nothing get no new position, so they never bounce between hubs. Each hub also learns how far every other hub holds its records.
- **Tombstone cleanup.** Hubs remove tombstones once every hub holds them and the record has been quiet for 60 days, and phones that were away too long download everything again. A randomized test with four hubs and late phones checks that no cleared value ever comes back and that the hubs always agree.
- **Fault-injection harness.** Real hubs and phones on one simulated clock and network, where requests and answers get lost, copies arrive late, nodes crash and restart, districts are cut off and clocks jump. A seed always gives the same run. After every simulated minute it checks that no hub lost a record, every change a hub acknowledged is still there, and no hub believes a record is held everywhere before it is. Six disaster stories, such as a flood cutting a district off for 12 hours or a hub going down during the rush, must end with every hub and phone agreeing.
- **Simulator.** Districts of phones that lose and regain signal, create and edit records, and sync at the same time with their hub, on a simulated clock. Hubs in a line catch up with each other while their links come and go. Each run checks that every phone ends with exactly the hub's records, and measures how long the hub takes to answer.

An end-to-end test runs two phones, each with its own SQLite file, syncing through the hub service and PostgreSQL, and another runs a district of 200 phones against it. Next is Raft consensus, the base for allocating boats and supplies that must never be handed out twice.
