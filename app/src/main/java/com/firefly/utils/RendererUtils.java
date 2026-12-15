package com.firefly.utils;

import com.movtery.plugins.renderer.RendererPlugin;

import java.util.*;

public class RendererUtils {
    private static final Map<String, String> pluginRendererValue = new HashMap<>();
    private static final Map<String, String> launcherRendererIds = new HashMap<>();

    public static String normalizeRendererId(String renderer) {
        if (renderer == null) return null;
        switch (renderer) {
            case "gallium_virgl": return "mesa_gallium_virgl";
            case "gallium_virgl_osmesa": return "osmesa_gallium_virgl";
            case "gallium_softpipe": return "mesa_gallium_softpipe";
            case "gallium_freedreno": return "mesa_gallium_freedreno";
            case "vulkan_zink":
            case "mesa_3d":
            case "opengles3_desktopgl_mesa2304":
            case "opengles3_desktopgl_mesa2520":
            case "opengles3_desktopgl_mesa2632":
            case "gallium_panfrost": return "mesa_gallium_zink";
            default: return renderer;
        }
    }

    public static void setPluginRendererArray() {
        if (RendererPlugin.isAvailable()) {
            RendererPlugin.getRendererList().forEach(renderer -> {
                if (renderer.getIdName() != null && renderer.getDes() != null) {
                    pluginRendererValue.put(renderer.getIdName(), renderer.getDes());
                }
            });
        }
    }

    public static void generateAndStoreUUIDs() {
        if (RendererPlugin.isAvailable()) {
            RendererPlugin.getRendererList().forEach(renderer -> {
                if (renderer.getIdName() != null && renderer.getId() != null) {
                    launcherRendererIds.put(renderer.getIdName(), renderer.getId());
                }
            });
        }
    }

    public static List<String> rendererIds() {
        List<String> ids = new ArrayList<>();
        launcherRendererIds.forEach((key, value) -> ids.add(key));
        return ids;
    }

}
