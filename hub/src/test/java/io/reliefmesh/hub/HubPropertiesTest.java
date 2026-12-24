package io.reliefmesh.hub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.reliefmesh.hub.HubProperties.Peer;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class HubPropertiesTest {

    @Test
    void aHubWithoutPeersPullsFromNoOne() {
        HubProperties properties = new HubProperties("hub-colombo", null, null);

        assertThat(properties.peers()).isEmpty();
        assertThat(properties.peerSyncInterval()).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void rejectsAHubWithoutAnId() {
        assertThatIllegalArgumentException().isThrownBy(() -> new HubProperties(" ", null, null));
    }

    @Test
    void rejectsPeersThatCannotWork() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HubProperties("hub-colombo", List.of(new Peer("hub-colombo", "localhost:9090")),
                        null))
                .withMessage("hub hub-colombo cannot be its own peer");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HubProperties("hub-colombo",
                        List.of(new Peer("hub-kandy", "kandy:9090"), new Peer("hub-kandy", "kandy-2:9090")), null))
                .withMessage("peer hub-kandy is listed twice");
        assertThatIllegalArgumentException().isThrownBy(() -> new Peer("hub-kandy", ""));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HubProperties("hub-colombo", null, Duration.ZERO));
    }
}
