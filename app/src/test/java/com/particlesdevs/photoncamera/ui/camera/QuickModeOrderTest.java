package com.particlesdevs.photoncamera.ui.camera;

import com.particlesdevs.photoncamera.api.CameraMode;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class QuickModeOrderTest {
    @Test public void firstUseContainsOnlyPhotoAndVideo() {
        assertEquals(Arrays.asList(CameraMode.PHOTO, CameraMode.VIDEO),
                QuickModeOrder.load(null, CameraMode.PHOTO).modes());
    }

    @Test public void migrationPreservesEveryPreviouslySelectedOptionalMode() {
        for (CameraMode mode : CameraMode.values()) {
            QuickModeOrder order = QuickModeOrder.load(null, mode);
            assertTrue(order.modes().contains(mode));
            assertEquals(order.save(), QuickModeOrder.load(order.save(), mode).save());
        }
    }

    @Test public void removeSelectedOptionalKeepsItHiddenAfterReload() {
        QuickModeOrder order = QuickModeOrder.load(null, CameraMode.NIGHT).remove(CameraMode.NIGHT);
        QuickModeOrder loaded = QuickModeOrder.load(order.save(), CameraMode.NIGHT);
        assertEquals("v1:PHOTO,VIDEO", loaded.save());
        assertEquals(2, loaded.displayIndex(CameraMode.NIGHT));
    }

    @Test public void addingAndDraggingBeforeOrAtEndUsesStableModes() {
        QuickModeOrder order = QuickModeOrder.load(null, CameraMode.PHOTO);
        order = order.placeBefore(CameraMode.RAWVIDEO, CameraMode.PHOTO);
        assertEquals("v1:RAWVIDEO,PHOTO,VIDEO", order.save());
        order = order.placeBefore(CameraMode.PHOTO, null);
        assertEquals("v1:RAWVIDEO,VIDEO,PHOTO", order.save());
        order = order.placeBefore(CameraMode.RAWVIDEO, CameraMode.PHOTO);
        assertEquals("v1:VIDEO,RAWVIDEO,PHOTO", order.save());
        assertEquals(order.save(), order.placeBefore(CameraMode.RAWVIDEO, CameraMode.RAWVIDEO).save());
    }

    @Test public void accessibleMoveAndRemovalRetainRequiredModes() {
        QuickModeOrder order = QuickModeOrder.load(null, CameraMode.NIGHT);
        order = order.move(CameraMode.NIGHT, -1).move(CameraMode.PHOTO, 1);
        assertEquals("v1:NIGHT,PHOTO,VIDEO", order.save());
        order = order.remove(CameraMode.NIGHT);
        assertEquals("v1:PHOTO,VIDEO", order.save());
        for (CameraMode fixed : new CameraMode[]{CameraMode.PHOTO, CameraMode.VIDEO}) {
            assertFalse(order.removable(fixed));
            QuickModeOrder retained = order;
            assertThrows(IllegalArgumentException.class, () -> retained.remove(fixed));
        }
    }

    @Test public void malformedUnknownDuplicateOrIncompletePreferencesAreExplicitErrors() {
        for (String invalid : new String[]{"", "v2:PHOTO,VIDEO", "v1:3,5",
                "v1:PHOTO,VIDEO,VIDEO", "v1:PHOTO", "v1:VIDEO", "v1:PHOTO,VIDEO,",
                "v1:PHOTO,VIDEO,MORE", "v1:PHOTO,VIDEO,UNKNOWN"}) {
            assertThrows(invalid, IllegalArgumentException.class,
                    () -> QuickModeOrder.load(invalid, CameraMode.PHOTO));
        }
    }

    @Test public void savedBackendIdsRemainUnchangedAndNeverEqualDisplayOrder() {
        assertEquals(0, CameraMode.UNLIMITED.ordinal());
        assertEquals(1, CameraMode.RAWVIDEO.ordinal());
        assertEquals(2, CameraMode.MOTION.ordinal());
        assertEquals(3, CameraMode.PHOTO.ordinal());
        assertEquals(4, CameraMode.NIGHT.ordinal());
        assertEquals(5, CameraMode.VIDEO.ordinal());
        QuickModeOrder order = QuickModeOrder.load("v1:VIDEO,PHOTO,NIGHT", CameraMode.PHOTO);
        assertEquals(1, order.displayIndex(CameraMode.PHOTO));
        assertEquals(0, order.displayIndex(CameraMode.VIDEO));
        assertEquals(3, order.displayIndex(CameraMode.UNLIMITED));
        assertEquals(6, CameraMode.values().length);
    }
}
