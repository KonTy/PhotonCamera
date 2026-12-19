package com.particlesdevs.photoncamera.capture;

import org.junit.Test;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Collections;
import static org.junit.Assert.*;

public class VideoRouteGuardTest {
    private VideoRouteGuard.Key key(String device, String output, String selection, String fps) {
        return new VideoRouteGuard.Key(device, output, selection, Collections.singletonMap("fps", fps));
    }

    @Test public void unknownIncludingUnadvertisedIsNotRejectedOrDeclaredSupported() {
        VideoRouteGuard guard = new VideoRouteGuard();
        assertNull(guard.rejection(new VideoRouteGuard.Key("0", "2", "0-2",
                Collections.singletonMap("advertised_8k60", false))));
    }

    @Test public void actualRejectionMatchesOnlyExactRouteAndSettings() {
        VideoRouteGuard guard = new VideoRouteGuard();
        guard.recordRejected(key("0", "2", "0-2", "500"), "session rejected");
        assertEquals("session rejected", guard.rejection(key("0", "2", "0-2", "500")));
        assertNull(guard.rejection(key("1", "2", "0-2", "500")));
        assertNull(guard.rejection(key("0", "3", "0-2", "500")));
        assertNull(guard.rejection(key("0", "2", "0-2-isz", "500")));
        assertNull(guard.rejection(key("0", "2", "0-2", "60")));
    }

    @Test public void settingsAndNestedSetsAreSnapshottedNotLiveOrMutable() {
        Map<String, Object> settings = new HashMap<>();
        HashSet<String> tags = new HashSet<>(Collections.singleton("a"));
        settings.put("fps", "30");
        settings.put("tags", tags);
        VideoRouteGuard.Key key = new VideoRouteGuard.Key("0", "2", "0-2", settings);
        settings.put("fps", "60");
        tags.add("b");
        assertEquals("30", key.settings.get("fps"));
        assertEquals(Collections.singleton("a"), key.settings.get("tags"));
        assertThrows(UnsupportedOperationException.class, () -> key.settings.put("fps", "500"));
    }

    @Test public void anotherControllerBackendLifetimeDoesNotInheritRejection() {
        VideoRouteGuard first = new VideoRouteGuard();
        first.recordRejected(key("0", "2", "0-2", "30"), "rejected");
        assertNull(new VideoRouteGuard().rejection(key("0", "2", "0-2", "30")));
    }

    @Test public void finiteCacheEvictsOldestWithoutChangingOtherModes() {
        VideoRouteGuard guard = new VideoRouteGuard();
        for (int i = 0; i < 33; i++) guard.recordRejected(key("0", "2", "0-2", "" + i), "rejected");
        assertNull(guard.rejection(key("0", "2", "0-2", "0")));
        assertEquals("rejected", guard.rejection(key("0", "2", "0-2", "32")));
    }

    @Test public void incompleteRouteIsExplicitInvalidInputNotAUniversalCacheKey() {
        assertThrows(IllegalArgumentException.class, () -> key(null, "2", "0-2", "30"));
        assertThrows(IllegalArgumentException.class, () -> key("0", "", "0-2", "30"));
    }
}
