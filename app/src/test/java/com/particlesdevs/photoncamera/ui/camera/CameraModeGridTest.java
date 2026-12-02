package com.particlesdevs.photoncamera.ui.camera;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class CameraModeGridTest {
    @Test public void normalTilesSelectStableIdentityAndEditTilesOnlyChangePinning() {
        CameraModeGrid grid = new CameraModeGrid(RuntimeEnvironment.getApplication());
        List<String> events = new ArrayList<>();
        CameraModeGrid.Actions actions = new CameraModeGrid.Actions() {
            public void select(String id) { events.add("select:" + id); }
            public void pin(String id, boolean pinned) { events.add("pin:" + id + ":" + pinned); }
        };
        List<CameraModeGrid.Entry> entries = List.of(
                new CameraModeGrid.Entry("PHOTO", "Photo", true, true),
                new CameraModeGrid.Entry("NIGHT", "Night", false, false),
                new CameraModeGrid.Entry("saved:123", "My long named mode", true, false));
        grid.showModes(entries, false, actions);
        assertEquals(4, grid.getColumnCount());
        assertTrue(grid.getChildAt(2).performClick());
        assertEquals(List.of("select:saved:123"), events);
        grid.showModes(entries, true, actions);
        assertFalse(grid.getChildAt(1).isClickable());
        assertFalse(pin(grid.getChildAt(0)).isEnabled());
        assertTrue(pin(grid.getChildAt(1)).performClick());
        assertTrue(pin(grid.getChildAt(2)).performClick());
        assertEquals(List.of("select:saved:123", "pin:NIGHT:true", "pin:saved:123:false"), events);
    }

    @Test public void staleTilesCannotAcquireActionsForAnotherIdentityAfterRebuild() {
        CameraModeGrid grid = new CameraModeGrid(RuntimeEnvironment.getApplication());
        List<String> selected = new ArrayList<>();
        CameraModeGrid.Actions actions = new CameraModeGrid.Actions() {
            public void select(String id) { selected.add(id); }
            public void pin(String id, boolean pinned) { fail("Not editing"); }
        };
        grid.showModes(List.of(new CameraModeGrid.Entry("first", "First", false, false)), false, actions);
        View old = grid.getChildAt(0);
        grid.showModes(List.of(new CameraModeGrid.Entry("second", "Second", false, false)), false, actions);
        assertFalse(old.performClick());
        grid.getChildAt(0).performClick();
        assertEquals(List.of("second"), selected);
        assertEquals("first", old.getTag());
    }

    private TextView pin(View tile) {
        return (TextView) ((ViewGroup) tile).getChildAt(1);
    }
}
