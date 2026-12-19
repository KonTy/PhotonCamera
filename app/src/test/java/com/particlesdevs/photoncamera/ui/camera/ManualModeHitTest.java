package com.particlesdevs.photoncamera.ui.camera;

import com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker;
import androidx.customview.widget.ExploreByTouchHelper;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ManualModeHitTest {
    private HorizontalPicker picker() throws Exception {
        HorizontalPicker picker = mock(HorizontalPicker.class, CALLS_REAL_METHODS);
        when(picker.getWidth()).thenReturn(1440);
        when(picker.getHeight()).thenReturn(150);
        when(picker.getScrollX()).thenReturn(576);
        set(picker, "itemWidth", 280);
        set(picker, "dividerSize", 8f);
        set(picker, "sideItems", 2);
        set(picker, "values", new CharSequence[]{"Night", "Photo", "Video"});
        return picker;
    }

    private void set(Object target, String name, Object value) throws Exception {
        Field field = HorizontalPicker.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private int hit(HorizontalPicker picker, float x, float y) throws Exception {
        Method hit = HorizontalPicker.class.getDeclaredMethod("getVisibleItemAt", float.class, float.class);
        hit.setAccessible(true);
        return (int) hit.invoke(picker, x, y);
    }

    @Test public void visibleCellsOutsideOldCentralBandAreActualTouchTargets() throws Exception {
        var picker = picker();
        assertEquals(0, hit(picker, 100, 75));
        assertEquals(1, hit(picker, 400, 75));
        Method outside = HorizontalPicker.class.getDeclaredMethod("isTouchOutsideInteractiveArea", float.class);
        outside.setAccessible(true);
        assertFalse((boolean) outside.invoke(picker, 100f));
    }

    @Test public void dividerAndEmptyMarginsAreNotModeTargets() throws Exception {
        var picker = picker();
        assertEquals(ExploreByTouchHelper.INVALID_ID, hit(picker, 282, 75));
        assertEquals(ExploreByTouchHelper.INVALID_ID, hit(picker, 1000, 75));
        assertEquals(ExploreByTouchHelper.INVALID_ID, hit(picker, 1440, 75));
        assertEquals(ExploreByTouchHelper.INVALID_ID, hit(picker, 100, 150));
        assertEquals(ExploreByTouchHelper.INVALID_ID, hit(picker, Float.NaN, 75));
    }

    @Test public void currentScrollChangesHitTargetsWithoutChangingModeList() throws Exception {
        var picker = picker();
        when(picker.getScrollX()).thenReturn(288);
        assertEquals(0, hit(picker, 400, 75));
        assertEquals(1, hit(picker, 700, 75));
    }
}
