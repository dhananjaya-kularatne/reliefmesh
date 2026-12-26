package io.reliefmesh.simulator;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.reliefmesh.sdk.GrpcSyncTransport;
import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Runs a simulated district from the command line and prints its report. */
public final class Main {

    static final String USAGE = """
            Usage: java -jar simulator.jar [--districts N] [--phones N] [--minutes N] [--seed N] [--hub HOST:PORT]
              --districts  districts in a line, each with its own hub in memory (default 1)
              --phones     phones in each district (default 1000)
              --minutes    simulated minutes (default 120)
              --seed       the same seed replays the same run (default 1)
              --hub        a running hub to sync with, for one district; without it, a hub in memory""";

    private Main() {
    }

    /** What to run, read from the command line. */
    record Command(Region region, Optional<String> hub) {

        static Command parse(String... args) {
            Map<String, String> options = new HashMap<>();
            for (int i = 0; i < args.length; i += 2) {
                if (!Set.of("--districts", "--phones", "--minutes", "--seed", "--hub").contains(args[i])) {
                    throw new IllegalArgumentException("unknown option: " + args[i]);
                }
                if (i + 1 == args.length) {
                    throw new IllegalArgumentException(args[i] + " needs a value");
                }
                options.put(args[i], args[i + 1]);
            }
            Scenario district = Scenario.district(number(options, "--phones", 1_000),
                    number(options, "--minutes", 120), number(options, "--seed", 1));
            Region region = Region.line(number(options, "--districts", 1), district);
            Optional<String> hub = Optional.ofNullable(options.get("--hub"));
            if (hub.isPresent() && region.districts() > 1) {
                throw new IllegalArgumentException("--hub runs one district; leave out --districts");
            }
            return new Command(region, hub);
        }

        private static int number(Map<String, String> options, String name, int fallback) {
            String value = options.get(name);
            try {
                return value == null ? fallback : Integer.parseInt(value);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(name + " must be a whole number: " + value);
            }
        }
    }

    public static void main(String[] args) throws InterruptedException {
        Command command;
        try {
            command = Command.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println(USAGE);
            System.exit(2);
            return;
        }
        if (command.hub().isEmpty()) {
            String hubs = command.region().districts() == 1 ? "a hub in memory" : "hubs in memory";
            System.out.println(describe(Simulation.run(command.region()), hubs));
            return;
        }
        ManagedChannel channel = ManagedChannelBuilder.forTarget(command.hub().get()).usePlaintext().build();
        try {
            GrpcSyncTransport hub = new GrpcSyncTransport(channel, Duration.ofSeconds(30));
            Report report = Simulation.run(command.region().district(), hub);
            System.out.println(describe(report, "the hub at " + command.hub().get()));
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    static String describe(Report report, String hub) {
        Outcome outcome = report.outcome();
        Load load = report.load();
        String who = outcome.districts() == 1
                ? String.format(Locale.ROOT, "%,d phones", outcome.phones())
                : String.format(Locale.ROOT, "%,d districts of %,d phones", outcome.districts(),
                        outcome.phones() / outcome.districts());
        String links = outcome.districts() == 1
                ? ""
                : String.format(Locale.ROOT, "%n  Links between hubs   up %.0f%%", outcome.linkShare() * 100);
        return String.format(Locale.ROOT, """
                %s, %,d simulated minutes, against %s
                  Records created      %,d
                  Changes made         %,d
                  Syncs                %,d (%,d failed)
                  Records at the hub   %,d
                  Largest outbox       %,d
                  Time with signal     %.0f%%%s
                  Every phone matches the hub: %s

                Hub calls  %,d in %.1f s, %,.0f a second (%,d failed)
                Call time  median %.1f ms, 95%% under %.1f ms, slowest %.1f ms""",
                who, outcome.minutes(), hub, outcome.recordsCreated(), outcome.changes(),
                outcome.syncs(), load.failedSyncs(), outcome.recordsAtHub(), outcome.largestOutbox(),
                outcome.signalShare() * 100, links, outcome.converged() ? "yes" : "NO", load.calls(),
                load.elapsed().toNanos() / 1e9, load.callsPerSecond(), load.failedCalls(),
                millis(load.medianCall()), millis(load.slowCall()), millis(load.slowestCall()));
    }

    private static double millis(Duration duration) {
        return duration.toNanos() / 1e6;
    }
}
