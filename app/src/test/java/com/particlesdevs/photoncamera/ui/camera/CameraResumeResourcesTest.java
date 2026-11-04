package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.media.MediaPlayer;
import android.os.Handler;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.app.PhotonCamera;

import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class CameraResumeResourcesTest {
    @Test public void obsoleteResumeReleasesBothUnpublishedPlayers() throws Exception {
        CameraFragment fragment = mock(CameraFragment.class, CALLS_REAL_METHODS);
        Activity owner = mock(Activity.class);
        field(fragment, "activity", owner);
        field(fragment, "resumeResourceGeneration", 2);
        MediaPlayer burst = mock(MediaPlayer.class), end = mock(MediaPlayer.class);
        publish(fragment, owner, 1, burst, end);
        verify(burst).release();
        verify(end).release();
        assertNull(field(fragment, "burstPlayer"));
        assertNull(field(fragment, "endPlayer"));
    }

    @Test public void pausedFragmentCannotPublishPlayers() throws Exception {
        CameraFragment fragment = mock(CameraFragment.class, CALLS_REAL_METHODS);
        Activity owner = mock(Activity.class);
        field(fragment, "activity", owner);
        field(fragment, "resumeResourceGeneration", 1);
        doReturn(false).when(fragment).isResumed();
        MediaPlayer burst = mock(MediaPlayer.class), end = mock(MediaPlayer.class);
        publish(fragment, owner, 1, burst, end);
        verify(burst).release();
        verify(end).release();
    }

    @Test public void currentResumeOwnsPlayersAndReleasesReplacedPlayers() throws Exception {
        CameraFragment fragment = mock(CameraFragment.class, CALLS_REAL_METHODS);
        Activity owner = mock(Activity.class);
        field(fragment, "activity", owner);
        field(fragment, "resumeResourceGeneration", 1);
        doReturn(true).when(fragment).isResumed();
        MediaPlayer oldBurst = mock(MediaPlayer.class), oldEnd = mock(MediaPlayer.class);
        field(fragment, "burstPlayer", oldBurst);
        field(fragment, "endPlayer", oldEnd);
        MediaPlayer burst = mock(MediaPlayer.class), end = mock(MediaPlayer.class);
        publish(fragment, owner, 1, burst, end);
        verify(oldBurst).release();
        verify(oldEnd).release();
        verify(burst, never()).release();
        verify(end, never()).release();
        assertSame(burst, field(fragment, "burstPlayer"));
        assertSame(end, field(fragment, "endPlayer"));
    }

    @Test public void staleCompletionCannotReplacePlayersOfLaterResume() throws Exception {
        CameraFragment fragment = mock(CameraFragment.class, CALLS_REAL_METHODS);
        Activity owner = mock(Activity.class);
        field(fragment, "activity", owner);
        field(fragment, "resumeResourceGeneration", 3);
        doReturn(true).when(fragment).isResumed();
        MediaPlayer currentBurst = mock(MediaPlayer.class), currentEnd = mock(MediaPlayer.class);
        field(fragment, "burstPlayer", currentBurst);
        field(fragment, "endPlayer", currentEnd);
        MediaPlayer staleBurst = mock(MediaPlayer.class), staleEnd = mock(MediaPlayer.class);
        publish(fragment, owner, 1, staleBurst, staleEnd);
        verify(staleBurst).release();
        verify(staleEnd).release();
        verify(currentBurst, never()).release();
        verify(currentEnd, never()).release();
        assertSame(currentBurst, field(fragment, "burstPlayer"));
        assertSame(currentEnd, field(fragment, "endPlayer"));
    }

    @Test public void secondFactoryFailureReleasesFirstPlayerAndPropagates() throws Exception {
        CameraFragment fragment = mock(CameraFragment.class, CALLS_REAL_METHODS);
        Activity owner = mock(Activity.class);
        MediaPlayer burst = mock(MediaPlayer.class);
        try (MockedStatic<MediaPlayer> players = mockStatic(MediaPlayer.class)) {
            players.when(() -> MediaPlayer.create(owner, R.raw.sound_burst2)).thenReturn(burst);
            players.when(() -> MediaPlayer.create(owner, R.raw.sound_end))
                    .thenThrow(new IllegalStateException("synthetic factory failure"));
            try {
                load(fragment, owner);
                fail("Factory failure was swallowed");
            } catch (InvocationTargetException error) {
                assertTrue(error.getCause() instanceof IllegalStateException);
            }
            verify(burst).release();
        }
    }

    @Test public void rejectedMainPublicationReleasesBothPlayers() throws Exception {
        CameraFragment fragment = mock(CameraFragment.class, CALLS_REAL_METHODS);
        Activity owner = mock(Activity.class);
        Handler handler = mock(Handler.class);
        when(handler.post(any(Runnable.class))).thenReturn(false);
        MediaPlayer burst = mock(MediaPlayer.class), end = mock(MediaPlayer.class);
        try (MockedStatic<MediaPlayer> players = mockStatic(MediaPlayer.class);
             MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class)) {
            players.when(() -> MediaPlayer.create(owner, R.raw.sound_burst2)).thenReturn(burst);
            players.when(() -> MediaPlayer.create(owner, R.raw.sound_end)).thenReturn(end);
            app.when(PhotonCamera::getMainHandler).thenReturn(handler);
            load(fragment, owner);
            verify(burst).release();
            verify(end).release();
        }
    }

    private static void publish(CameraFragment fragment, Activity owner, int generation,
                                MediaPlayer burst, MediaPlayer end) throws Exception {
        Method method = CameraFragment.class.getDeclaredMethod("publishResumePlayers",
                Activity.class, int.class, MediaPlayer.class, MediaPlayer.class);
        method.setAccessible(true);
        method.invoke(fragment, owner, generation, burst, end);
    }

    private static void load(CameraFragment fragment, Activity owner) throws Exception {
        Method method = CameraFragment.class.getDeclaredMethod("loadResumePlayers", Activity.class, int.class);
        method.setAccessible(true);
        method.invoke(fragment, owner, 1);
    }

    private static Object field(Object owner, String name) throws Exception {
        Field field = CameraFragment.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void field(Object owner, String name, Object value) throws Exception {
        Field field = CameraFragment.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }
}
