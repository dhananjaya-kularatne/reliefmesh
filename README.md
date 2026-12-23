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

## Running the simulator

The build packages the simulator as a runnable jar. Without `--hub` it runs against the hub logic in memory:

```sh
java -jar simulator/target/simulator-0.4.0-SNAPSHOT-exec.jar --phones 1000 --minutes 120 --seed 1
```

To run it against the real hub, start PostgreSQL in Docker, then the hub, then the simulator with the hub's address:

```sh
docker run -d --name reliefmesh-db -p 5432:5432 \
  -e POSTGRES_DB=reliefmesh -e POSTGRES_USER=reliefmesh -e POSTGRES_PASSWORD=reliefmesh postgres:18-alpine

RELIEFMESH_HUB_ID=hub-local SPRING_DATASOURCE_PASSWORD=reliefmesh java -jar hub/target/hub-0.4.0-SNAPSHOT.jar

java -jar simulator/target/simulator-0.4.0-SNAPSHOT-exec.jar --phones 1000 --minutes 120 --hub localhost:9090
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

## Status

Early development. Working so far:

- **CRDT library.** A hybrid logical clock, version vectors, grow-only and up-down counters, a last-writer-wins register and map, and an add-wins observed-remove set. Every type is tested against the merge laws and for convergence across replicas exchanging changes over an unreliable network.
- **Relief records.** Rescue requests, shelter status, supply needs and missing persons, with validated fields that merge field by field.
- **District hub.** A Spring Boot service that stores records in PostgreSQL and serves devices over gRPC. Devices push their changes and pull everything that changed since their last sync.
- **Client SDK.** Keeps records in SQLite on the device, so volunteers can create and change them with no connection. Changes wait in an outbox and are sent the next time the device reaches a hub; a dropped connection loses nothing.
- **Sync on poor connections.** Rescue requests and missing persons travel before other records in both directions, so a short signal is spent on them first. Messages are compressed with gzip, about five times smaller for typical records. On a weak link the device retries with smaller batches instead of failing, and an interrupted sync resumes where it stopped.

- **Simulator.** A district of phones that lose and regain signal, create and edit records, and sync at the same time with a hub, on a simulated clock. Each run checks that every phone ends with exactly the hub's records, and measures how long the hub takes to answer.

An end-to-end test runs two phones, each with its own SQLite file, syncing through the hub service and PostgreSQL, and another runs a district of 200 phones against it. Next is syncing hubs with each other when the links between districts come back.
