package net.kdt.pojavlaunch.firefly.prefs.screens;

import static com.firefly.utils.ToastUtils.Toast;
import static net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences.PREF_RENDERER;
import static net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences.PREF_EXP_SETUP;
import static net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences.PREF_INITIAL_FRAMEBUFFER;
import static net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences.PREF_LOADER_OVERRIDE;
import static net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences.PREF_NOTCH_SIZE;
import static net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences.PREF_USE_ALTERNATE_SURFACE;
import static net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences.PREF_ZINK_PREFER_SYSTEM_DRIVER;

import android.content.Intent;
import android.app.AlertDialog;
import android.net.Uri;
import android.content.res.Configuration;
import android.os.Bundle;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreference;
import androidx.preference.ListPreference;

import com.firefly.feature.MesaDownloader;
import com.firefly.utils.ListUtils;
import com.firefly.utils.MesaUtils;
import com.firefly.utils.PGWTools;
import com.movtery.plugins.driver.DriverPlugin;
import com.firefly.ui.dialog.CustomDialog;
import com.firefly.ui.dialog.ListViewDialog;
import com.firefly.ui.prefs.ChooseMesaListPref;

import android.content.SharedPreferences;
import android.os.Build;
import android.text.InputFilter;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.Toast;

import net.kdt.pojavlaunch.firefly.PojavApplication;
import net.kdt.pojavlaunch.firefly.mobileglues.MobileGluesSettingsActivity;
import net.kdt.pojavlaunch.firefly.R;
import net.kdt.pojavlaunch.firefly.Tools;
import net.kdt.pojavlaunch.firefly.prefs.CustomSeekBarPreference;
import net.kdt.pojavlaunch.firefly.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.firefly.utils.VulkanCapabilities;
import net.kdt.pojavlaunch.firefly.utils.VulkanChecker;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fragment for any settings video related
 */
public class LauncherPreferenceVideoFragment extends LauncherPreferenceFragment {

    private static final int FILE_SELECT_CODE = 100;
    private static volatile String FILE_SELECT = "NONE";
    private EditText mSetVideoResolution;
    private EditText mMesaGLVersion;
    private EditText mMesaGLSLVersion;
    private String expRenderer;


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
        final ListPreference configBridgePref = requirePreference("configBridge", ListPreference.class);
        final ChooseMesaListPref CMesaLibP = requirePreference("CMesaLibrary", ChooseMesaListPref.class);
        final ListPreference externalDriverP = requirePreference("externalDriverPlugin", ListPreference.class);
        final ListPreference CDriverModelP = requirePreference("CDriverModels", ListPreference.class);
        final ListPreference CMesaLDOP = requirePreference("ChooseMldo", ListPreference.class);
        final ListPreference CLibGLGLP =  requirePreference("CLibglGL", ListPreference.class);

        setListPreference(rendererListPref, "renderer");
        setListPreference(configBridgePref, "configBridge");
        setListPreference(CMesaLibP, "CMesaLibrary");
        setExternalDriverPreference(externalDriverP);
        setListPreference(CDriverModelP, "CDriverModels");
        setListPreference(CMesaLDOP, "ChooseMldo");
        setListPreference(CLibGLGLP, "CLibglGL");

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

        configBridgePref.setOnPreferenceChangeListener((pre, obj) -> {
            Tools.BRIDGE_CONFIG = (String) obj;
            return true;
        });

        CMesaLibP.setOnPreferenceChangeListener((pre, obj) -> {
            Tools.MESA_LIBS = (String) obj;
            setListPreference(CDriverModelP, "CDriverModels");
            CDriverModelP.setValueIndex(0);
            return true;
        });
        CMesaLibP.setImportButton(getString(R.string.pgw_settings_cml_add), view -> handleFileSelection("ADD_MESA"));
        CMesaLibP.setDownloadButton(getString(R.string.preference_extra_mesa_download), view -> isDownloadMesa());

        externalDriverP.setOnPreferenceChangeListener((pre, obj) -> {
            LauncherPreferences.PREF_EXTERNAL_DRIVER = (String) obj;
            return true;
        });

        CDriverModelP.setOnPreferenceChangeListener((pre, obj) -> {
            Tools.DRIVER_MODEL = (String) obj;
            return true;
        });

        CMesaLDOP.setOnPreferenceChangeListener((pre, obj) -> {
            Tools.LOADER_OVERRIDE = (String) obj;
            return true;
        });

        CLibGLGLP.setOnPreferenceChangeListener((pre, obj) -> {
            Tools.LIBGL_GL = (String) obj;
            return true;
        });

        SwitchPreference expRendererPref = requirePreference("ExperimentalSetup", SwitchPreference.class);
        expRendererPref.setOnPreferenceChangeListener((p, v) -> {
            if ((boolean) v) {
                onExpRendererDialog((SwitchPreference) p, rendererListPref);
                return false;
            }
            ((SwitchPreference) p).setChecked(false);
            onChangeRenderer(rendererListPref);
            setListPreference(rendererListPref, "renderer");
            return true;
        });

        // Custom GL/GLSL
        final PreferenceCategory customMesaVersionPref = requirePreference("customMesaVersionPref", PreferenceCategory.class);
        SwitchPreference setSystemVersion = requirePreference("ebSystem", SwitchPreference.class);
        setSystemVersion.setOnPreferenceChangeListener((p, v) -> {
            if (!(boolean) v) return false;
            closeOtherCustomMesaPref(customMesaVersionPref);
            return true;
        });

        SwitchPreference setSpecificVersion = requirePreference("ebSpecific", SwitchPreference.class);
        setSpecificVersion.setOnPreferenceChangeListener((p, v) -> {
            if (!(boolean) v) return false;
            closeOtherCustomMesaPref(customMesaVersionPref);
            return true;
        });

        SwitchPreference setGLVersion = requirePreference("ebCustom", SwitchPreference.class);
        setGLVersion.setOnPreferenceChangeListener((p, v) -> {
            if (!(boolean) v) return false;
            closeOtherCustomMesaPref(customMesaVersionPref);
            return true;
        });
        setGLVersion.setOnPreferenceClickListener(preference -> {
            showSetGLVersionDialog();
            return true;
        });

        SwitchPreference useDRMShim = requirePreference("ebDrmShim", SwitchPreference.class);
        useDRMShim.setOnPreferenceChangeListener((p, v) -> {
            if ((boolean) v) {
                showUseDRMShimDialog((SwitchPreference) p);
                return false;
            }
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
        requirePreference("InitialFrameBuffer").setVisible(PREF_EXP_SETUP);
        requirePreference("MesaRendererChoose").setVisible(PREF_EXP_SETUP);
        requirePreference("customMesaVersionPref").setVisible(PREF_EXP_SETUP);
        requirePreference("customMesaLoaderDriverOverride").setVisible(PREF_EXP_SETUP);
        requirePreference("osmesaInfo").setVisible(PREF_EXP_SETUP);
        requirePreference("glInitialFrameBuffer").setVisible(PREF_INITIAL_FRAMEBUFFER);
        requirePreference("ebChooseMldo").setVisible(PGWTools.isAdrenoGPU());
        requirePreference("ChooseMldo").setVisible(PREF_LOADER_OVERRIDE);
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

    private void setListPreference(ListPreference listPreference, String preferenceKey) {
        ListUtils.ListAndArray array = null;
        String value = listPreference.getValue();
        if (preferenceKey.equals("CMesaLibrary")) {
            array = ListUtils.getCompatibleCMesaLib(getContext());
            boolean have = false;
            for (int a = 0; a < array.getList().size(); a++) {
                if (array.getList().get(a).equalsIgnoreCase(value)) {
                    have = true;
                    break;
                }
            }
            if (!have) {
                value = array.getList().get(0);
                listPreference.setValue(value);
            }
            Tools.MESA_LIBS = value;
        }

        if (preferenceKey.equals("renderer")) {
            array = ListUtils.getCompatibleRenderers(getContext());
            Tools.LOCAL_RENDERER = value;
        }

        if (preferenceKey.equals("configBridge")) {
            array = ListUtils.getCompatibleConfigBridge(getContext());
            Tools.BRIDGE_CONFIG = value;
        }

        if (preferenceKey.equals("CDriverModels")) {
            array = ListUtils.getCompatibleCDriverModel(getContext());
            Tools.DRIVER_MODEL = value;
        }

        if (preferenceKey.equals("ChooseMldo")) {
            array = ListUtils.getCompatibleCMesaLDO(getContext());
            Tools.LOADER_OVERRIDE = value;
        }

        if (preferenceKey.equals("CLibglGL")) {
            array = ListUtils.getCompatibleLibGLGL(getContext());
            Tools.LIBGL_GL = value;
        }

        listPreference.setEntries(array.getArray());
        listPreference.setEntryValues(array.getList().toArray(new String[0]));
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

    private void closeOtherCustomMesaPref(PreferenceCategory customMesaVersionPref) {
        for (int i = 0; i < customMesaVersionPref.getPreferenceCount(); i++) {
            Preference closepref = customMesaVersionPref.getPreference(i);
            if (closepref instanceof SwitchPreference) {
                ((SwitchPreference) closepref).setChecked(false);
            }
        }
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

    private void onExpRendererDialog(SwitchPreference pre, ListPreference rendererListPref) {
        new CustomDialog.Builder(getContext())
                .setTitle(getString(R.string.preference_rendererexp_alertdialog_warning))
                .setMessage(getString(R.string.preference_rendererexp_alertdialog_message))
                .setConfirmListener(R.string.preference_rendererexp_alertdialog_done, customView -> {
                    pre.setChecked(true);
                    onChangeRenderer(rendererListPref);
                    setListPreference(rendererListPref, "renderer");
                    return true;
                })
                .setCancelListener(R.string.preference_rendererexp_alertdialog_cancel, customView -> true)
                .setCancelable(false)
                .setDraggable(true)
                .build()
                .show();
    }

    // Custom Mesa GL/GLSL Version
    private void showSetGLVersionDialog() {
    LayoutInflater inflater = requireActivity().getLayoutInflater();
    View view = inflater.inflate(R.layout.dialog_mesa_version, null);

    EditText mMesaGLVersion = view.findViewById(R.id.mesa_gl_version);
    EditText mMesaGLSLVersion = view.findViewById(R.id.mesa_glsl_version);
    RadioGroup profileGroup = view.findViewById(R.id.mesa_gl_profile_group);
    RadioButton profileCore = view.findViewById(R.id.core_profile);
    RadioButton profileCompat = view.findViewById(R.id.compatibility_profile);

    String currentGlVer = LauncherPreferences.PREF_MESA_GL_VERSION;
    
    if (currentGlVer != null && currentGlVer.toUpperCase().endsWith("FC")) {
        profileCore.setChecked(true);
        mMesaGLVersion.setText(currentGlVer.replaceAll("(?i)FC", "")); // Visible number only
    } else {
        profileCompat.setChecked(true);
        mMesaGLVersion.setText(currentGlVer);
    }

    mMesaGLSLVersion.setText(LauncherPreferences.PREF_MESA_GLSL_VERSION);

    new CustomDialog.Builder(getContext())
            .setCustomView(view)
            .setCancelable(false)
            .setConfirmListener(R.string.alertdialog_done, customView -> {
                String rawGlVersion = mMesaGLVersion.getText().toString().trim();
                String glslVersion = mMesaGLSLVersion.getText().toString().trim();

                String cleanNumber = rawGlVersion.replaceAll("(?i)(FC|COMPAT)", "");

                if (!isValidGLNumber(cleanNumber) || !isValidGLSLVersion(glslVersion)) {
                    if (!isValidGLNumber(cleanNumber)) {
                        mMesaGLVersion.setError("Invalid version (2.8 - 4.6)");
                    }
                    if (!isValidGLSLVersion(glslVersion)) {
                        mMesaGLSLVersion.setError("Invalid GLSL version (280 - 460)");
                    }
                    return false;
                }

                String finalGlVersion;
                if (profileGroup.getCheckedRadioButtonId() == R.id.core_profile) {
                    finalGlVersion = cleanNumber + "FC"; // Core Profile
                } else {
                    finalGlVersion = cleanNumber;       // Compatibility Profile
                }

                LauncherPreferences.PREF_MESA_GL_VERSION = finalGlVersion;
                LauncherPreferences.PREF_MESA_GLSL_VERSION = glslVersion;

                LauncherPreferences.DEFAULT_PREF.edit()
                        .putString("mesaGLVersion", LauncherPreferences.PREF_MESA_GL_VERSION)
                        .putString("mesaGLSLVersion", LauncherPreferences.PREF_MESA_GLSL_VERSION)
                        .apply();

                return true;
            })
            .setCancelListener(R.string.alertdialog_cancel, customView -> true)
            .setDraggable(true)
            .build()
            .show();
    }

    // Check whether the GL/GLSL version is within the acceptable range
    private boolean isValidGLNumber(String version) {
      if (version == null || version.isEmpty()) return false;
        try {
          float num = Float.parseFloat(version);
           return num >= 2.8f && num <= 4.6f;
             } 
             catch (NumberFormatException e) {
            return false;
        }
    }

    private boolean isValidGLSLVersion(String version) {
      if (version == null || version.isEmpty()) return false;
        try {
          int num = Integer.parseInt(version);
            return num >= 280 && num <= 460;
              } 
              catch (NumberFormatException e) {
             return false;
        }
    }
    
    private void onChangeRenderer(ListPreference rendererListPref) {
        String rendererValue = LauncherPreferences.DEFAULT_PREF.getString("renderer", null);
        if ("mesa_3d".equals(rendererValue)) {
            if (expRenderer != null) {
                LauncherPreferences.DEFAULT_PREF.edit().putString("renderer", expRenderer).apply();
                rendererListPref.setValue(expRenderer);
            } else rendererListPref.setValueIndex(0);
        } else if ("vulkan_zink".equals(rendererValue)
                || "virglrenderer".equals(rendererValue)
                || "freedreno".equals(rendererValue)
                || "panfrost".equals(rendererValue)) {
            expRenderer = rendererValue;
            LauncherPreferences.DEFAULT_PREF.edit().putString("renderer", "mesa_3d").apply();
            rendererListPref.setValue("mesa_3d");
        }
    }

    private void isDownloadMesa() {
        String[] sources = {"Auto", "GitHub", "GHPROXY(CloudFlare)", "GHPROXY(TW)", "GHPROXY(Fastly CDN)", "GHPROXY(EdgeOne)"};
        new ListViewDialog.Builder(requireContext())
            .setTitle(R.string.pgw_settings_choose_download_source)
            .setCancelable(false)
            .setItems(sources, (s, i) -> loadMesaList(i))
            .setCancelListener(R.string.alertdialog_cancel, v -> true)
            .build()
            .show();
    }

    private void loadMesaList(int dls) {
        CustomDialog dialog = new CustomDialog.Builder(requireContext())
                .setTitle(getString(R.string.preference_rendererexp_mesa_download_load))
                .setCancelable(false)
                .setConfirmListener(R.string.alertdialog_cancel, customView -> {
                    MesaDownloader.cancelDownload();
                    return true;
                })
                .build();
        dialog.show();
        MesaDownloader.initialize(requireContext());
        PojavApplication.sExecutorService.execute(() -> {
            List<String> list = MesaDownloader.getMesaList(dls);
            boolean isCancelled = MesaDownloader.isDownloadCancelled();
            if (isCancelled) return;
            requireActivity().runOnUiThread(() -> {
                dialog.dismiss();

                if (list == null) {
                    CustomDialog Dialog1 = new CustomDialog.Builder(requireActivity())
                            .setTitle(getString(R.string.preference_rendererexp_mesa_get_fail))
                            .setConfirmListener(R.string.alertdialog_done, customView -> true)
                            .build();
                    Dialog1.show();
                } else {
                    final String[] items = list.toArray(new String[0]);
                    ListViewDialog Dialog2 = new ListViewDialog.Builder(requireActivity())
                            .setTitle(R.string.preference_rendererexp_mesa_select_download)
                            .setItems(items, (item, i) -> {
                                if (i == null || i < 0 || i >= items.length)
                                    return;
                                downloadMesa(items[i]);
                            })
                            .setCancelListener(R.string.alertdialog_cancel, v -> true)
                            .build();
                    Dialog2.show();
                }
            });
        });
    }

    private void downloadMesa(String version) {
        CustomDialog dialog = new CustomDialog.Builder(requireContext())
                .setTitle(getString(R.string.preference_rendererexp_mesa_downloading))
                .setCancelable(false)
                .setConfirmListener(R.string.alertdialog_cancel, customView -> {
                    MesaDownloader.cancelDownload();
                    return true;
                })
                .build();
        dialog.show();    
        MesaDownloader.initialize(requireContext());
        PojavApplication.sExecutorService.execute(() -> {
            boolean data = MesaDownloader.downloadMesaFile(version);
            boolean isCancelled = MesaDownloader.isDownloadCancelled();
            if (isCancelled) return;
            requireActivity().runOnUiThread(() -> {
                dialog.dismiss();
                if (data) {
                    boolean success = MesaDownloader.saveMesaFile(version);
                    if (success) {
                        Toast(requireContext(), R.string.preference_rendererexp_mesa_downloaded);
                    setListPreference(requirePreference("CMesaLibrary", ChooseMesaListPref.class), "CMesaLibrary");
                    } else {
                        Toast(requireContext(), R.string.preference_rendererexp_mesa_download_fail);
                    }
                } else {
                    CustomDialog Dialog1 = new CustomDialog.Builder(requireActivity())
                            .setTitle(getString(R.string.preference_rendererexp_mesa_download_fail))
                            .setConfirmListener(R.string.alertdialog_done, customView -> true)
                            .build();
                    Dialog1.show();
                }
            });
        });
    }

    private void showUseDRMShimDialog(SwitchPreference pre) {
        new CustomDialog.Builder(getContext())
                .setMessage(getString(R.string.drm_shim_warning))
                .setConfirmListener(R.string.preference_rendererexp_alertdialog_done, customView -> {
                    pre.setChecked(true);
                    return true;
                })
                .setCancelListener(R.string.preference_rendererexp_alertdialog_cancel, customView -> true)
                .setCancelable(false)
                .setDraggable(true)
                .build()
                .show();
    }

    private void handleFileSelection(String selectType) {
        FILE_SELECT = selectType;
        onSelectFile();
    }

    private void onSelectFile() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("application/octet-stream");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(intent, "Select .so file"), FILE_SELECT_CODE);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_SELECT_CODE && resultCode == getActivity().RESULT_OK && data != null) {
            Uri fileUri = data.getData();
            if (fileUri == null || FILE_SELECT == null) return;
            switch (FILE_SELECT) {
                case "ADD_MESA":
                    setMesaNameDialog(fileUri);
                    break;
                default:
                    // Nothing to do here
                    break;
            }
            FILE_SELECT = "NONE";
        }
    }

    private void setMesaNameDialog(Uri fileUri) {
        EditText input = new EditText(getActivity());
        input.setHint(getString(R.string.pgw_settings_cml_format));
        input.setFilters(new InputFilter[]{(source, start, end, dest, dstart, dend) -> {
            for (int i = start; i < end; i++) {
                char c = source.charAt(i);
                if (!Character.isDigit(c) && c != '.' && c != 'x') return "";
            }
            return null;
        }});
        new CustomDialog.Builder(getActivity())
            .setTitle(getString(R.string.pgw_settings_cml_version_name))
            .setCustomView(input)
            .setConfirmListener(android.R.string.ok, customView -> {
                String folderName = input.getText().toString().trim();
                if (folderName.isEmpty()) {
                    input.setError(getString(R.string.global_error_field_empty));
                    return false;
                } else if (!folderName.matches("(\\d{2}|xx)\\.(\\d|x)\\.(\\d|x)")) {
                    input.setError(getString(R.string.pgw_settings_cml_Illegitimate));
                    return false;
                }
                boolean success = MesaUtils.INSTANCE.saveMesaVersion(getActivity(), fileUri, folderName);
                String message = getString(success ? R.string.pgw_settings_cml_saved : R.string.pgw_settings_cml_save_fail);
                Toast(getActivity(), message);
                if (success) {
                    setListPreference(requirePreference("CMesaLibrary", ChooseMesaListPref.class), "CMesaLibrary");
                }
                return true;
            })
            .setCancelListener(android.R.string.cancel, customView -> true)
            .setCancelable(false)
            .build()
            .show();
    }

}
