package com.particlesdevs.photoncamera.ui.camera;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.CaptureModeIds;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class QuickModeOrderTest {
    private static final String PV = "v3:built-in:photo,built-in:video";

    @Test public void firstUseCentersPhotoBetweenNightAndVideo() {
        assertEquals(Arrays.asList(CaptureModeIds.NIGHT, CaptureModeIds.PHOTO, CaptureModeIds.VIDEO),
                QuickModeOrder.load(null, CameraMode.PHOTO).ids());
    }

    @Test public void migrationPreservesEveryPreviouslySelectedOptionalMode() {
        for (CameraMode mode : CameraMode.values()) {
            QuickModeOrder order = QuickModeOrder.load(null, mode);
            assertTrue(order.ids().contains(QuickModeOrder.idFor(mode)));
            assertEquals(order.save(), QuickModeOrder.load(order.save(), mode).save());
        }
    }

    @Test public void removeSelectedOptionalKeepsItHiddenAfterReload() {
        QuickModeOrder order = QuickModeOrder.load(null, CameraMode.NIGHT).remove(CameraMode.NIGHT);
        QuickModeOrder loaded = QuickModeOrder.load(order.save(), CameraMode.NIGHT);
        assertEquals("v3:built-in:photo,built-in:video", loaded.save());
        assertEquals(2, loaded.displayIndex(CameraMode.NIGHT));
    }

    @Test public void addingAndDraggingBeforeOrAtEndUsesStableModes() {
        QuickModeOrder order = QuickModeOrder.load(PV, CameraMode.PHOTO);
        order = order.placeBefore(CameraMode.RAWVIDEO, CameraMode.PHOTO);
        assertEquals("v3:built-in:rawvideo,built-in:photo,built-in:video", order.save());
        order = order.placeBefore(CameraMode.PHOTO, null);
        assertEquals("v3:built-in:rawvideo,built-in:video,built-in:photo", order.save());
        order = order.placeBefore(CameraMode.RAWVIDEO, CameraMode.PHOTO);
        assertEquals("v3:built-in:video,built-in:rawvideo,built-in:photo", order.save());
        assertEquals(order.save(), order.placeBefore(CameraMode.RAWVIDEO, CameraMode.RAWVIDEO).save());
    }

    @Test public void accessibleMoveAndRemovalRetainRequiredModes() {
        QuickModeOrder order = QuickModeOrder.load(PV + ",built-in:night", CameraMode.NIGHT);
        order = order.move(CameraMode.NIGHT, -1).move(CameraMode.PHOTO, 1);
        assertEquals("v3:built-in:night,built-in:photo,built-in:video", order.save());
        order = order.remove(CameraMode.NIGHT);
        assertEquals("v3:built-in:photo,built-in:video", order.save());
        for (CameraMode fixed : new CameraMode[]{CameraMode.PHOTO, CameraMode.VIDEO}) {
            assertFalse(order.removable(fixed));
            QuickModeOrder retained = order;
            assertThrows(IllegalArgumentException.class, () -> retained.remove(fixed));
        }
    }

    @Test public void malformedUnknownDuplicateOrIncompletePreferencesAreExplicitErrors() {
        for (String invalid : new String[]{"", "v3:PHOTO,VIDEO", "v1:3,5",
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
        assertEquals(6, CameraMode.PANORAMA.ordinal());
        QuickModeOrder order = QuickModeOrder.load("v1:VIDEO,PHOTO,NIGHT", CameraMode.PHOTO);
        assertEquals(1, order.displayIndex(CameraMode.PHOTO));
        assertEquals(0, order.displayIndex(CameraMode.VIDEO));
        assertEquals(3, order.displayIndex(CameraMode.UNLIMITED));
        assertEquals(7, CameraMode.values().length);
    }

    @Test public void v1MigrationRetainsAllLegacyModesAndTheirExactOrder() {
        QuickModeOrder order = QuickModeOrder.load(
                "v1:MOTION,NIGHT,VIDEO,RAWVIDEO,PHOTO,UNLIMITED", CameraMode.PHOTO);
        assertEquals(Arrays.asList("built-in:motion", CaptureModeIds.NIGHT, CaptureModeIds.VIDEO,
                "built-in:rawvideo", CaptureModeIds.PHOTO, "built-in:unlimited"), order.ids());
        assertEquals(order.ids(), QuickModeOrder.load(order.save(), CameraMode.VIDEO).ids());
    }

    @Test public void v2CaptureIdentitiesPinMoveRemoveAndReloadWithoutCollapsingFamilies() {
        for (String id : Arrays.asList(CaptureModeIds.TIMELAPSE, CaptureModeIds.NIGHT_TIMELAPSE,
                CaptureModeIds.HYPERLAPSE, CaptureModeIds.SUPER_STEADY, CaptureModeIds.SLOW_MOTION,
                CaptureModeIds.SCREEN_OFF_RECORDING)) {
            QuickModeOrder order = QuickModeOrder.load("v1:PHOTO,VIDEO", CameraMode.PHOTO)
                    .placeBefore(id, null).move(id, -1);
            assertEquals(Arrays.asList(CaptureModeIds.PHOTO, id, CaptureModeIds.VIDEO), order.ids());
            assertEquals(1, order.displayIndex(id));
            assertEquals(order.ids(), QuickModeOrder.load(order.save(), CameraMode.VIDEO).ids());
            assertEquals(Arrays.asList(CaptureModeIds.PHOTO, CaptureModeIds.VIDEO), order.remove(id).ids());
        }
        assertTrue(QuickModeOrder.available(CaptureModeIds.HYPERLAPSE));
        QuickModeOrder panorama = QuickModeOrder.load(PV, CameraMode.PHOTO)
                .placeBefore(CaptureModeIds.PANORAMA, null);
        assertTrue(QuickModeOrder.available(CaptureModeIds.PANORAMA));
        assertEquals(Arrays.asList(CaptureModeIds.PHOTO, CaptureModeIds.VIDEO,
                CaptureModeIds.PANORAMA), panorama.ids());
    }

    @Test public void v2OldDefaultMigratesToNightPhotoVideoRest() {
        QuickModeOrder order = QuickModeOrder.load(
                "v2:built-in:photo,built-in:video,built-in:panorama", CameraMode.PHOTO);
        assertEquals("v3:built-in:night,built-in:photo,built-in:video,built-in:panorama", order.save());
    }

    @Test public void v2CustomOrderKeepsOrderAndMovesNightLeftOfPhoto() {
        QuickModeOrder order = QuickModeOrder.load(
                "v2:built-in:rawvideo,built-in:video,built-in:photo,built-in:night", CameraMode.PHOTO);
        assertEquals("v3:built-in:rawvideo,built-in:video,built-in:night,built-in:photo", order.save());
        assertEquals(order.save(), QuickModeOrder.load(order.save(), CameraMode.PHOTO).save());
    }
}
