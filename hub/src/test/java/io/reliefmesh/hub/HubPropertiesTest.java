package io.reliefmesh.hub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.reliefmesh.hub.HubProperties.Peer;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class HubPropertiesTest {

    private static final List<Peer> KANDY = List.of(new Peer("hub-kandy", "kandy:9090"));

    @Test
    void aHubWithoutPeersPullsFromNoOne() {
        HubProperties properties = new HubProperties("hub-colombo", null, null, null);

        assertThat(properties.peers()).isEmpty();
        assertThat(properties.peerSyncInterval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.region()).isEmpty();
    }

    @Test
    void rejectsAHubWithoutAnId() {
        assertThatIllegalArgumentException().isThrownBy(() -> new HubProperties(" ", null, null, null));
    }

    @Test
    void rejectsPeersThatCannotWork() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HubProperties("hub-colombo", List.of(new Peer("hub-colombo", "localhost:9090")),
                        null, null))
                .withMessage("hub hub-colombo cannot be its own peer");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HubProperties("hub-colombo",
                        List.of(new Peer("hub-kandy", "kandy:9090"), new Peer("hub-kandy", "kandy-2:9090")),
                        null, null))
                .withMessage("peer hub-kandy is listed twice");
        assertThatIllegalArgumentException().isThrownBy(() -> new Peer("hub-kandy", ""));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HubProperties("hub-colombo", null, Duration.ZERO, null));
    }

    @Test
    void acceptsARegionWithThisHubAndEveryPeer() {
        HubProperties properties = new HubProperties("hub-colombo", KANDY, null,
                List.of("hub-colombo", "hub-kandy", "hub-galle"));

        assertThat(properties.region()).containsExactly("hub-colombo", "hub-kandy", "hub-galle");
    }

    @Test
    void rejectsARegionThatLeavesAHubOut() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HubProperties("hub-colombo", KANDY, null, List.of("hub-kandy")))
                .withMessage("reliefmesh.hub.region must include this hub, hub-colombo");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HubProperties("hub-colombo", KANDY, null, List.of("hub-colombo")))
                .withMessage("reliefmesh.hub.region must include the peer hub-kandy");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HubProperties("hub-colombo", null, null, List.of("hub-colombo", "hub-colombo")))
                .withMessage("reliefmesh.hub.region lists a hub twice: [hub-colombo, hub-colombo]");
    }
}
