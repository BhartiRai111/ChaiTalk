package com.chaitalk.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class PresenceStoreTest {
    LocalPresenceStore store = new LocalPresenceStore();

    @Test
    void onlyFirstConnectAndLastDisconnectAreTransitions() {
        assertThat(store.connect("u1", "tab1")).isTrue();
        assertThat(store.connect("u1", "tab2")).isFalse();
        assertThat(store.disconnect("u1", "tab1")).isFalse();   // still has tab2: stays online
        assertThat(store.onlineAmong(Set.of("u1", "u2"))).containsExactly("u1");
        assertThat(store.disconnect("u1", "tab2")).isTrue();
        assertThat(store.onlineAmong(Set.of("u1"))).isEmpty();
    }

    @Test
    void disconnectOfUnknownSessionIsHarmless() {
        assertThat(store.disconnect("ghost", "x")).isFalse();
    }
}
