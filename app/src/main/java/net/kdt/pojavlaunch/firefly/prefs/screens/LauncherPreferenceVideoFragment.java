package net.kdt.pojavlaunch.firefly.prefs.screens;

import static net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences.PREF_RENDERER;
import static net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences.PREF_NOTCH_SIZE;
import static net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences.PREF_USE_ALTERNATE_SURFACE;
import static net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences.PREF_ZINK_PREFER_SYSTEM_DRIVER;

import android.content.Intent;
import android.app.AlertDialog;
import android.os.Bundle;
import androidx.preference.Preference;
import androidx.preference.SwitchPreference;
import androidx.preference.ListPreference;

import com.firefly.utils.ListUtils;
import com.firefly.utils.PGWTools;
import com.movtery.plugins.driver.DriverPlugin;
import com.firefly.ui.dialog.CustomDialog;

import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;

import net.kdt.pojavlaunch.firefly.mobileglues.MobileGluesSettingsActivity;
import net.kdt.pojavlaunch.firefly.R;
import net.kdt.pojavlaunch.firefly.Tools;
import net.kdt.pojavlaunch.firefly.prefs.CustomSeekBarPreference;
import net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.firefly.utils.VulkanCapabilities;
import net.kdt.pojavlaunch.firefly.utils.VulkanChecker;

import java.util.ArrayList;
import java.util.List;

/**
 * Fragment for any settings video related
 */
public class LauncherPreferenceVideoFragment extends LauncherPreferenceFragment {

    private EditText mSetVideoResolution;


    @Override
    public void onCreatePreferences(Bundle b, String str) {
        addPreferencesFromResource(R.xml.pref_video);
        // Get values
        int scaleFactor = LauncherPreferences.PREF_SCALE_FACTOR;

        //Disable notch checking behavior on android 8.1 and below.
        requirePreference("ignoreNotch").setVisible(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && PREF_NOTCH_SIZE > 0);

        CustomSeekBarPreference seek5 = requirePreference("resolutionRatio",
                CustomSeekBarPreference.class);

        if (scaleFactor > 100) {
            seek5.setRange(25, scaleFactor);
        } else {
            seek5.setRange(25, 100);
        }

        seek5.setValue(scaleFactor);
        seek5.setSuffix(" %");

        // #724 bug fix
        if (scaleFactor < 25) {
            seek5.setValue(100);
        }

        seek5.setOnPreferenceClickListener(preference -> {
            setVideoResolutionDialog(seek5);
            return true;
        });

        // Sustained performance is only available since Nougat
        SwitchPreference sustainedPerfSwitch = requirePreference("sustainedPerformance",
                SwitchPreference.class);
        sustainedPerfSwitch.setVisible(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N);

        SwitchPreference useSystemVulkan = requirePreference("zinkPreferSystemDriver", SwitchPreference.class);
        if (!Tools.checkVulkanSupport(useSystemVulkan.getContext().getPackageManager())) {
            useSystemVulkan.setVisible(false);
        }
        useSystemVulkan.setOnPreferenceChangeListener((p, v) -> {
            if ((boolean) v && PGWTools.isAdrenoGPU()) {
                onCheckGPUDialog(p);
                return false;
            }
            return true;
        });

        Preference mgRendererSettingsPref = requirePreference("renderer_mobileglues_settings", Preference.class);
        mgRendererSettingsPref.setOnPreferenceClickListener(preference -> {
            mgRendererSettings();
            return true;
        });

        final ListPreference rendererListPref = requirePreference("renderer", ListPreference.class);
        final ListPreference graphicsApiPref = requirePreference("graphicsApi", ListPreference.class);
        final Preference vulkanCheckerPref = requirePreference("vulkan_checker", Preference.class);
        final ListPreference externalDriverP = requirePreference("externalDriverPlugin", ListPreference.class);

        setListPreference(rendererListPref, "renderer");
        setExternalDriverPreference(externalDriverP);

        rendererListPref.setOnPreferenceChangeListener((pre, obj) -> {
            String currentRenderer = (String) obj;
            Tools.LOCAL_RENDERER = currentRenderer;
            mgRendererSettingsPref.setVisible(currentRenderer.equals("opengles3_mges"));
            return true;
        });

        graphicsApiPref.setOnPreferenceChangeListener((pre, obj) -> {
            LauncherPreferences.PREF_GRAPHICS_API = (String) obj;
            return true;
        });

        vulkanCheckerPref.setOnPreferenceClickListener(preference -> {
            checkVulkanCapabilities();
            return true;
        });

        externalDriverP.setOnPreferenceChangeListener((pre, obj) -> {
            LauncherPreferences.PREF_EXTERNAL_DRIVER = (String) obj;
            return true;
        });

        computeVisibility();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String s) {
        super.onSharedPreferenceChanged(p, s);
        computeVisibility();
    }

    private void computeVisibility() {
        requirePreference("force_vsync").setVisible(PREF_USE_ALTERNATE_SURFACE);
        requirePreference("externalDriverPlugin").setVisible(PGWTools.isAdrenoGPU() && !PREF_ZINK_PREFER_SYSTEM_DRIVER);
        requirePreference("renderer_mobileglues_settings").setVisible(PREF_RENDERER.equals("opengles3_mges"));
    }

    private void setVideoResolutionDialog(CustomSeekBarPreference seek) {
        LayoutInflater inflater = requireActivity().getLayoutInflater();
        View view = inflater.inflate(R.layout.dialog_video_resolution, null);
        mSetVideoResolution = view.findViewById(R.id.set_resolution);
        mSetVideoResolution.setText(String.valueOf(seek.getValue()));
        new CustomDialog.Builder(requireContext())
                .setCustomView(view)
                .setConfirmListener(R.string.alertdialog_done, customView -> {
                    String checkValue = mSetVideoResolution.getText().toString();
                    if (checkValue.isEmpty()) {
                        mSetVideoResolution.setError(getString(R.string.global_error_field_empty));
                        return false;
                    }
                    int Value;
                    try {
                        Value = Integer.parseInt(checkValue);
                    } catch (NumberFormatException e) {
                        Log.e("VideoResolution", e.toString());
                        // mSetVideoResolution.setError(e.toString());
                        mSetVideoResolution.setError(requireContext().getString(R.string.setting_set_resolution_outofrange, checkValue));
                        return false;
                    }
                    if (Value < 25 || Value > 1000) {
                        if (Value < 25) {
                            mSetVideoResolution.setError(requireContext().getString(R.string.setting_set_resolution_too_small, 25));
                        }
                        if (Value > 1000) {
                            mSetVideoResolution.setError(requireContext().getString(R.string.setting_set_resolution_too_big, 1000));
                        }
                        return false;
                    }
                    if (Value > 100) {
                        seek.setRange(25, Value);
                    } else {
                        seek.setRange(25, 100);
                    }
                    seek.setValue(Value);
                    return true;
                })
                .setCancelListener(R.string.alertdialog_cancel, customView -> true)
                .setDraggable(true)
                .build()
                .show();
    }

    private void mgRendererSettings() {
        startActivity(new Intent(requireContext(), MobileGluesSettingsActivity.class));
    }

    private void setListPreference(ListPreference preference, String key) {
        ListUtils.RenderersList renderers = ListUtils.getCompatibleRenderers(requireContext());
        preference.setEntries(renderers.getArray());
        preference.setEntryValues(renderers.getList().toArray(new String[0]));
        if (!renderers.getList().contains(preference.getValue())) preference.setValueIndex(0);
        Tools.LOCAL_RENDERER = preference.getValue();
    }

    private void setExternalDriverPreference(ListPreference preference) {
        DriverPlugin.initDrivers(requireContext());
        List<DriverPlugin.Driver> drivers = DriverPlugin.getDrivers();
        List<String> entries = new ArrayList<>();
        List<String> values = new ArrayList<>();
        entries.add(getString(R.string.global_default));
        values.add("default");
        for (DriverPlugin.Driver driver : drivers) {
            entries.add(driver.getName());
            values.add(driver.getPackageName());
        }
        if (!values.contains(preference.getValue())) preference.setValue("default");
        preference.setEntries(entries.toArray(new String[0]));
        preference.setEntryValues(values.toArray(new String[0]));
    }

    private void onCheckGPUDialog(Preference pre) {
        new CustomDialog.Builder(getContext())
                .setTitle("No No No No No!")
                .setMessage(getString(R.string.worning_system_vulkan_adreno))
                .setConfirmListener(R.string.preference_rendererexp_alertdialog_done, customView -> {
                    ((SwitchPreference) pre).setChecked(true);
                    return true;
                })
                .setCancelListener(R.string.alertdialog_cancel, customView -> true)
                .setCancelable(false)
                .setDraggable(true)
                .build()
                .show();
    }

    private void checkVulkanCapabilities() {
        final android.content.Context context = requireContext();
        final AlertDialog progressDialog = new AlertDialog.Builder(context)
                .setMessage(R.string.global_waiting)
                .setCancelable(false)
                .create();
        progressDialog.show();

        new Thread(() -> {
            DriverPlugin.initDrivers(context);
            DriverPlugin.Driver driver = DriverPlugin.getSelectedDriver(LauncherPreferences.PREF_EXTERNAL_DRIVER);
            boolean useTurnip = !LauncherPreferences.PREF_ZINK_PREFER_SYSTEM_DRIVER;
            String driverPath = useTurnip
                    ? (driver == null ? Tools.NATIVE_LIB_DIR : driver.getLibraryPath())
                    : null;
            VulkanCapabilities capabilities = VulkanChecker.checkCapabilities(
                    driverPath,
                    useTurnip ? new java.io.File(Tools.DIR_CACHE, "vulkan_check") : null
            );

            if (!isAdded()) return;
            requireActivity().runOnUiThread(() -> {
                if (progressDialog.isShowing()) progressDialog.dismiss();
                showVulkanCheckResult(capabilities, useTurnip);
            });
        }, "Vulkan capability check").start();
    }

    private void showVulkanCheckResult(VulkanCapabilities capabilities, boolean useTurnip) {
        StringBuilder message = new StringBuilder();
        boolean supported = capabilities != null && capabilities.isAllSupported();
        message.append(getString(supported
                ? R.string.preference_vulkan_check_supported
                : R.string.preference_vulkan_check_unsupported));

        if (capabilities != null) {
            message.append("\n\n").append(getString(R.string.preference_vulkan_check_version,
                    capabilities.getVersionString()));
            message.append("\n").append(getString(R.string.preference_vulkan_check_turnip, useTurnip));
            if (supported) {
                appendRequirements(message, R.string.preference_vulkan_check_extensions,
                        VulkanCapabilities.REQUIRED_EXTENSIONS);
                appendRequirements(message, R.string.preference_vulkan_check_features,
                        VulkanCapabilities.REQUIRED_FEATURES);
            } else {
                appendRequirements(message, R.string.preference_vulkan_check_missing_extensions,
                        capabilities.getMissingExtensions());
                appendRequirements(message, R.string.preference_vulkan_check_missing_features,
                        capabilities.getMissingFeatures());
            }
        }

        new CustomDialog.Builder(requireContext())
                .setTitle(getString(R.string.preference_vulkan_check_title))
                .setScrollMessage(message.toString())
                .setConfirmListener(android.R.string.ok, view -> true)
                .build()
                .show();
    }

    private void appendRequirements(StringBuilder message, int title, List<String> requirements) {
        message.append("\n\n").append(getString(title));
        if (requirements.isEmpty()) {
            message.append("\n-");
            return;
        }
        for (String requirement : requirements) {
            message.append("\n").append(requirement);
        }
    }

}
