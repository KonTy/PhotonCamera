package com.particlesdevs.photoncamera.ui.camera;

import android.content.Context;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaRecorder;
import android.util.Range;
import android.util.Size;

import java.util.List;

/** Query only. No camera open, surfaces, codec allocation or session creation. */
@androidx.annotation.RequiresApi(35)
final class RateQuery {
    private RateQuery() {}

    static String inspect(Context context, String spec) throws Exception {
        if (!spec.matches("[0-9]{1,3}:[1-9][0-9]{0,3}x[1-9][0-9]{0,3}:[1-9][0-9]{0,2}"))
            throw new IllegalArgumentException("Expected camera:WxH:fps");
        String[] fields = spec.split(":");
        Size size = Size.parseSize(fields[1]);
        int fps = Integer.parseInt(fields[2]);
        CameraManager manager = context.getSystemService(CameraManager.class);
        if (!manager.isCameraDeviceSetupSupported(fields[0])) return "query unavailable";
        CameraDevice.CameraDeviceSetup setup = manager.getCameraDeviceSetup(fields[0]);
        CaptureRequest.Builder request = setup.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
        request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, new Range<>(fps, fps));
        OutputConfiguration output = new OutputConfiguration(size, MediaRecorder.class);
        StringBuilder answer = new StringBuilder(spec);
        for (int type : new int[]{SessionConfiguration.SESSION_REGULAR, SessionConfiguration.SESSION_HIGH_SPEED}) {
            SessionConfiguration config = new SessionConfiguration(type, List.of(output));
            config.setSessionParameters(request.build());
            answer.append(type == SessionConfiguration.SESSION_REGULAR ? " regular=" : " highSpeed=");
            try {
                answer.append(setup.isSessionConfigurationSupported(config));
            } catch (IllegalArgumentException | UnsupportedOperationException e) {
                answer.append(e.getClass().getSimpleName());
            }
        }
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (!info.isEncoder() || !info.isHardwareAccelerated() || info.isAlias()) continue;
            for (String mime : info.getSupportedTypes()) {
                if (!mime.equals("video/avc") && !mime.equals("video/hevc")) continue;
                var caps = info.getCapabilitiesForType(mime).getVideoCapabilities();
                if (caps != null && caps.areSizeAndRateSupported(size.getWidth(), size.getHeight(), fps))
                    answer.append(' ').append(info.getName()).append(':').append(caps.getBitrateRange());
            }
        }
        return answer.toString();
    }
}
