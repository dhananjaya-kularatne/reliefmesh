package io.reliefmesh.hub;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The hub's settings, from {@code reliefmesh.hub.*} properties or the matching environment
 * variables, such as {@code RELIEFMESH_HUB_ID}.
 *
 * @param id this hub's ID, such as {@code hub-colombo}. It names the hub's sequence of
 *           changes, so every hub needs its own, and it must never change: devices would
 *           otherwise download everything again.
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
