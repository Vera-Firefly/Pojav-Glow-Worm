package com.firefly.utils;

import android.content.Context;
import android.content.res.Resources;

import java.util.ArrayList;
import java.util.List;
import java.io.File;

import net.kdt.pojavlaunch.firefly.R;

import com.movtery.plugins.renderer.RendererPlugin;

public class ListUtils {
    private static RenderersList sCompatibleRenderers;

    public static interface ListAndArray {
        List<String> getList();

        String[] getArray();
    }

    public static class RenderersList implements ListAndArray {
        public final List<String> rendererIds;
        public final String[] rendererDisplayNames;

        public RenderersList(List<String> rendererIds, String[] rendererDisplayNames) {
            this.rendererIds = rendererIds;
            this.rendererDisplayNames = rendererDisplayNames;
        }

        @Override
        public List<String> getList() {
            return rendererIds;
        }

        @Override
        public String[] getArray() {
            return rendererDisplayNames;
        }
    }

    /**
     * Return the renderers that are compatible with this device
     */
    public static RenderersList getCompatibleRenderers(Context context) {
        Resources resources = context.getResources();
        String[] defaultRenderers = resources.getStringArray(R.array.renderer_values);
        String[] defaultRendererNames = resources.getStringArray(R.array.renderer);
        List<String> rendererIds = new ArrayList<>(defaultRenderers.length);
        List<String> rendererNames = new ArrayList<>(defaultRendererNames.length);
        for (int i = 0; i < defaultRenderers.length; i++) {
            String rendererlist = defaultRenderers[i];
            if (rendererlist.contains("virgl") &&
                    !new File(context.getApplicationInfo().nativeLibraryDir, "libOSMesa_8.so").isFile()) continue;
            if ((rendererlist.equals("opengles3_desktopgl_mesa2632") ||
                    rendererlist.equals("vulkan_zink") || rendererlist.equals("gallium_softpipe")) &&
                    !"arm64-v8a".equals(android.os.Build.SUPPORTED_ABIS[0])) continue;
            if (rendererlist.equals("vkgl") &&
                    (!new File(context.getApplicationInfo().nativeLibraryDir, "libVKGL32.so").isFile() ||
                     !new File(context.getApplicationInfo().nativeLibraryDir, "libVKGL32_EGL.so").isFile())) continue;
            rendererIds.add(rendererlist);
            rendererNames.add(defaultRendererNames[i]);
        }
        // 渲染器插件
        if (RendererPlugin.isAvailable()) {
            RendererPlugin.getRendererList().forEach(renderer -> {
                rendererIds.add(renderer.getIdName());
                rendererNames.add(renderer.getDes());
            });
        }
        sCompatibleRenderers = new RenderersList(rendererIds,
                rendererNames.toArray(new String[0]));

        return sCompatibleRenderers;
    }

}
