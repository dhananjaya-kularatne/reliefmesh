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

## Status

Early development. Working so far:

- **CRDT library.** A hybrid logical clock, version vectors, grow-only and up-down counters, a last-writer-wins register and map, and an add-wins observed-remove set. Every type is tested against the merge laws and for convergence across replicas exchanging changes over an unreliable network.
- **Relief records.** Rescue requests, shelter status, supply needs and missing persons, with validated fields that merge field by field.
- **District hub.** A Spring Boot service that stores records in PostgreSQL and serves devices over gRPC. Devices push their changes and pull everything that changed since their last sync.
- **Client SDK.** Keeps records in SQLite on the device, so volunteers can create and change them with no connection. Changes wait in an outbox and are sent the next time the device reaches a hub; a dropped connection loses nothing.
- **Sync on poor connections.** Rescue requests and missing persons travel before other records in both directions, so a short signal is spent on them first. Messages are compressed with gzip, about five times smaller for typical records. On a weak link the device retries with smaller batches instead of failing, and an interrupted sync resumes where it stopped.

An end-to-end test runs two phones, each with its own SQLite file, syncing through the hub service and PostgreSQL. Next is a simulator that runs thousands of volunteer devices going offline and online against a hub.
