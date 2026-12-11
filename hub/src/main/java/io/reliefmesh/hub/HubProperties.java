package io.reliefmesh.hub;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The hub's settings. {@code id} names its sequence of changes, so it must be unique and never
 * change.
 */
@ConfigurationProperties("reliefmesh.hub")
public record HubProperties(String id) {

    public HubProperties {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException(
                    "reliefmesh.hub.id is not set; give every hub its own ID, for example RELIEFMESH_HUB_ID=hub-colombo");
        }
    }
}
