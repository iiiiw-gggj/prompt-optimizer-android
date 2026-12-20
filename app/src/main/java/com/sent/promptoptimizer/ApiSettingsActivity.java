package com.sent.promptoptimizer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native AI studio for endpoint, protocol, model discovery and generation settings. */
public final class ApiSettingsActivity extends Activity {
    private static final int BG = Color.rgb(11, 16, 13);
    private static final int SURFACE = Color.rgb(20, 27, 22);
    private static final int SURFACE_ALT = Color.rgb(27, 37, 30);
    private static final int LINE = Color.rgb(43, 57, 47);
    private static final int LIME = Color.rgb(201, 244, 139);
    private static final int LIME_DARK = Color.rgb(99, 153, 85);
    private static final int TEXT = Color.rgb(241, 244, 237);
    private static final int MUTED = Color.rgb(154, 168, 155);
    private static final int QUIET = Color.rgb(113, 128, 116);
    private static final String[] PROVIDERS = {
        ApiProfile.PROVIDER_OPENAI,
        ApiProfile.PROVIDER_DEEPSEEK,
        ApiProfile.PROVIDER_OPENROUTER,
        ApiProfile.PROVIDER_OLLAMA,
        ApiProfile.PROVIDER_ANTHROPIC,
        ApiProfile.PROVIDER_GEMINI,
        ApiProfile.PROVIDER_CUSTOM
    };
    private static final String[] PROTOCOLS = {
        ApiProfile.PROTOCOL_CHAT_COMPLETIONS,
        ApiProfile.PROTOCOL_RESPONSES,
        ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES,
        ApiProfile.PROTOCOL_GEMINI
    };
    private static final String[] THINKING_LEVELS = {"自动", "低", "中", "高"};
    private static final String[] THINKING_VALUES = {
        ApiProfile.THINKING_AUTO, ApiProfile.THINKING_LOW,
        ApiProfile.THINKING_MEDIUM, ApiProfile.THINKING_HIGH
    };

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ApiConfigStore config;
    private Spinner providerField;
    private EditText urlField;
    private EditText modelField;
    private EditText profileNameField;
    private EditText keyField;
    private EditText maxInputTokensField;
    private EditText maxTokensField;
    private Spinner protocolField;
    private Spinner thinkingField;
    private SeekBar temperatureField;
    private TextView temperatureValue;
    private TextView activeProfileLabel;
    private LinearLayout savedProfilePreview;
    private ScrollView pageScroll;
    private TextView browseProfilesButton;
    private TextView newProfileButton;
    private TextView deleteProfileButton;
    private CheckBox allowHttp;
    private CheckBox clearSavedKey;
    private TextView saveButton;
    private TextView testButton;
    private TextView fetchButton;
    private String selectedProtocol = ApiProfile.PROTOCOL_CHAT_COMPLETIONS;
    private String editingProfileId;
    private String lastProvider;
    private boolean loadingProfile;
    private boolean tokenVisible;
    private boolean requestInProgress;
    private OpenAiCompatibleClient.Call activeCall;
    private AlertDialog profileBrowserDialog;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        config = new ApiConfigStore(getApplicationContext());
        setContentView(createScreen());
    }

    private View createScreen() {
        LinearLayout root = column();
        root.setBackgroundColor(BG);

        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(20), dp(12), dp(20), dp(11));
        TextView back = text("‹", 30, LIME);
        back.setGravity(Gravity.CENTER);
        back.setBackground(ripple(SURFACE_ALT, 15));
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout titleStack = column();
        titleStack.setPadding(dp(12), 0, 0, 0);
        TextView eyebrow = text("PROMPT NOTES   /   AI STUDIO", 9, LIME);
        eyebrow.setLetterSpacing(0.11f);
        eyebrow.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        TextView title = text("模型连接", 21, TEXT);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titleStack.addView(eyebrow);
        titleStack.addView(title);
        top.addView(titleStack, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = text("完成", 12, MUTED);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(15), dp(11), dp(15), dp(11));
        close.setBackground(ripple(SURFACE, 14));
        close.setOnClickListener(v -> finish());
        top.addView(close);
        root.addView(top, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        pageScroll = scroll;
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        LinearLayout content = column();
        content.setPadding(dp(20), dp(7), dp(20), dp(26));
        content.setClipToPadding(false);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        content.addView(heroCard(), spaced(0, 18));
        addSectionHeader(content, "00", "已保存配置", "可搜索、切换或新建模型连接");
        addProfileManager(content);
        addSectionHeader(content, "01", "服务商", "选择你的模型平台");
        addProviderPicker(content);

        addSectionHeader(content, "02", "连接协议", "按 API 文档选择");
        addProtocolPicker(content);

        addSectionHeader(content, "03", "连接信息", "地址、密钥与模型");
        addConnectionCard(content);

        addSectionHeader(content, "04", "生成偏好", "上下文估算、输出长度与思考强度");
        addGenerationCard(content);

        allowHttp = new CheckBox(this);
        allowHttp.setText("我确认本地 HTTP 会明文传输提示词和 API Key，仅用于可信的本机或局域网服务");
        allowHttp.setTextColor(MUTED);
        allowHttp.setTextSize(11);
        allowHttp.setLineSpacing(dp(3), 1f);
        allowHttp.setButtonTintList(ColorStateList.valueOf(LIME));
        allowHttp.setChecked(config.isHttpAllowed());
        allowHttp.setPadding(dp(2), dp(4), dp(2), dp(4));
        content.addView(allowHttp, spaced(11, 6));
        updateHttpVisibility();
        urlField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updateHttpVisibility(); }
            @Override public void afterTextChanged(Editable value) {}
        });
        if (config.listProfiles().isEmpty()) beginNewProfile(false);
        else loadProfileIntoForm(config.readProfile());

        LinearLayout footer = column();
        footer.setPadding(dp(18), dp(10), dp(18), dp(13));
        footer.setBackgroundColor(BG);
        View divider = new View(this);
        divider.setBackgroundColor(LINE);
        root.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        testButton = action("连接测试", false);
        testButton.setOnClickListener(v -> {
            if (requestInProgress) cancelActiveRequest();
            else testApi();
        });
        saveButton = action("保存并启用 AI   ↗", true);
        saveButton.setOnClickListener(v -> saveAndEnable());
        footer.addView(testButton, new LinearLayout.LayoutParams(-1, dp(47)));
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(-1, dp(50));
        saveLp.topMargin = dp(8);
        footer.addView(saveButton, saveLp);
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        playEntrance(content);
        return root;
    }

    private View heroCard() {
        LinearLayout hero = column();
        hero.setPadding(dp(17), dp(16), dp(17), dp(16));
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{Color.rgb(29, 49, 35), Color.rgb(23, 37, 29), Color.rgb(20, 31, 27)});
        gradient.setCornerRadius(dp(23));
        gradient.setStroke(dp(1), Color.rgb(61, 91, 60));
        hero.setBackground(gradient);
        LinearLayout overline = row();
        overline.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = text("✦  PERSONAL AI", 9, LIME);
        badge.setLetterSpacing(0.12f);
        badge.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        overline.addView(badge, new LinearLayout.LayoutParams(0, -2, 1));
        TextView local = text("●  密钥仅存本机", 9, MUTED);
        overline.addView(local);
        TextView headline = text("把常用模型，\n连接成你的工作台。", 20, TEXT);
        headline.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        headline.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(-1, -2);
        headLp.topMargin = dp(13);
        hero.addView(overline);
        hero.addView(headline, headLp);
        TextView caption = text("自定义服务 · 即时获取模型 · 一键切换协议", 10, MUTED);
        LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(-1, -2);
        capLp.topMargin = dp(8);
        hero.addView(caption, capLp);
        return hero;
    }

    private void addSectionHeader(LinearLayout parent, String number, String title, String hint) {
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = text(number, 9, LIME);
        badge.setGravity(Gravity.CENTER);
        badge.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        badge.setBackground(round(SURFACE_ALT, 9, LINE, 1));
        header.addView(badge, new LinearLayout.LayoutParams(dp(31), dp(28)));
        TextView name = text(title, 14, TEXT);
        name.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(-2, -2);
        nameLp.leftMargin = dp(10);
        header.addView(name, nameLp);
        TextView assist = text(hint, 9, QUIET);
        assist.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        header.addView(assist, new LinearLayout.LayoutParams(0, -2, 1));
        parent.addView(header, spaced(17, 10));
    }

    private void addProfileManager(LinearLayout parent) {
        LinearLayout card = column();
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(round(SURFACE, 17, LINE, 1));
        LinearLayout heading = row();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        activeProfileLabel = text("正在编辑配置", 12, TEXT);
        activeProfileLabel.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        heading.addView(activeProfileLabel, new LinearLayout.LayoutParams(0, -2, 1));
        browseProfilesButton = text("⌕  浏览", 10, LIME);
        browseProfilesButton.setGravity(Gravity.CENTER);
        browseProfilesButton.setPadding(dp(10), dp(9), dp(10), dp(9));
        browseProfilesButton.setBackground(ripple(SURFACE_ALT, 12, LINE, 1));
        browseProfilesButton.setOnClickListener(v -> browseProfiles());
        heading.addView(browseProfilesButton);
        card.addView(heading);

        LinearLayout actions = row();
        actions.setGravity(Gravity.CENTER_VERTICAL);
        newProfileButton = text("＋ 新建配置", 10, LIME);
        newProfileButton.setGravity(Gravity.CENTER);
        newProfileButton.setPadding(dp(12), dp(10), dp(12), dp(10));
        newProfileButton.setBackground(ripple(SURFACE_ALT, 12, LINE, 1));
        newProfileButton.setOnClickListener(v -> beginNewProfile());
        actions.addView(newProfileButton, new LinearLayout.LayoutParams(0, dp(40), 1));
        deleteProfileButton = text("删除当前", 10, MUTED);
        deleteProfileButton.setGravity(Gravity.CENTER);
        deleteProfileButton.setPadding(dp(12), dp(10), dp(12), dp(10));
        deleteProfileButton.setBackground(ripple(SURFACE_ALT, 12, LINE, 1));
        LinearLayout.LayoutParams deleteLp = new LinearLayout.LayoutParams(0, dp(40), 1);
        deleteLp.leftMargin = dp(8);
        actions.addView(deleteProfileButton, deleteLp);
        deleteProfileButton.setOnClickListener(v -> deleteCurrentProfile());
        card.addView(actions, spaced(9, 0));
        savedProfilePreview = column();
        card.addView(savedProfilePreview, spaced(8, 0));
        parent.addView(card, new LinearLayout.LayoutParams(-1, -2));
        editingProfileId = config.getActiveProfileId();
        updateActiveProfileLabel(config.readProfile());
    }

    private void updateActiveProfileLabel(ApiProfile profile) {
        if (activeProfileLabel == null) return;
        String name = profile.getName().trim().isEmpty()
            ? profile.getProvider() + " · " + profile.getModel() : profile.getName();
        activeProfileLabel.setMaxLines(2);
        activeProfileLabel.setText((isPersistedProfile(profile.getId()) ? "▣  " : "草稿 · ") + name);
        renderSavedProfilePreview();
        boolean saved = false;
        for (ApiProfile item : config.listProfiles()) if (item.getId().equals(profile.getId())) { saved = true; break; }
        if (deleteProfileButton != null) {
            deleteProfileButton.setEnabled(saved && !requestInProgress);
            deleteProfileButton.setAlpha(saved ? 1f : 0.45f);
        }
    }

    private void renderSavedProfilePreview() {
        if (savedProfilePreview == null) return;
        savedProfilePreview.removeAllViews();
        List<ApiProfile> saved = config.listProfiles();
        browseProfilesButton.setText("浏览 (" + saved.size() + ")");
        if (saved.isEmpty()) {
            savedProfilePreview.addView(text("还没有已保存配置，填写后点击底部保存。", 10, QUIET));
            return;
        }
        for (int i = 0; i < Math.min(3, saved.size()); i++) {
            ApiProfile profile = saved.get(i);
            String name = profile.getName().isEmpty() ? profile.getModel() : profile.getName();
            TextView item = text((profile.getId().equals(editingProfileId) ? "✓  " : "○  ") + name
                + "\n" + protocolShort(profile) + " · " + profile.getModel(), 10, MUTED);
            item.setPadding(dp(10), dp(8), dp(10), dp(8));
            item.setBackground(ripple(SURFACE_ALT, 11, LINE, 1));
            item.setContentDescription("切换配置 " + name);
            item.setOnClickListener(v -> { if (!requestInProgress) switchSavedProfile(profile); });
            savedProfilePreview.addView(item, spaced(4, 0));
        }
        if (saved.size() > 3) savedProfilePreview.addView(text("其余配置可通过「浏览」搜索选择", 9, QUIET), spaced(5, 0));
    }

    private void switchSavedProfile(ApiProfile profile) {
        try {
            config.selectProfile(profile.getId());
            loadProfileIntoForm(profile);
        } catch (RuntimeException exception) { error(exception.getMessage()); }
    }

    private void browseProfiles() {
        List<ApiProfile> profiles = config.listProfiles();
        if (profiles.isEmpty()) {
            Toast.makeText(this, "还没有已保存的模型配置", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout panel = column();
        panel.setPadding(dp(18), dp(14), dp(18), dp(10));
        panel.setBackgroundColor(SURFACE);
        TextView title = text("模型配置库", 17, TEXT);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        panel.addView(title);
        TextView helper = text("点击配置后载入设置页；修改后点底部保存。", 10, MUTED);
        panel.addView(helper, spaced(4, 9));
        EditText search = edit("", "按名称、服务商或模型搜索", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        panel.addView(search, spaced(0, 8));
        ListView list = new ListView(this);
        list.setDivider(new ColorDrawable(LINE));
        list.setDividerHeight(dp(1));
        list.setBackground(round(BG, 13, LINE, 1));
        ArrayAdapter<ApiProfile> adapter = new ArrayAdapter<ApiProfile>(this, android.R.layout.simple_list_item_2, android.R.id.text1, profiles) {
            private List<ApiProfile> visible = new java.util.ArrayList<>(profiles);
            @Override public int getCount() { return visible.size(); }
            @Override public ApiProfile getItem(int position) { return visible.get(position); }
            @Override public android.widget.Filter getFilter() {
                return new android.widget.Filter() {
                    @Override protected FilterResults performFiltering(CharSequence constraint) {
                        String query = constraint == null ? "" : constraint.toString().trim().toLowerCase(Locale.ROOT);
                        java.util.ArrayList<ApiProfile> matches = new java.util.ArrayList<>();
                        for (ApiProfile profile : profiles) {
                            if (profile.toString().toLowerCase(Locale.ROOT).contains(query)) matches.add(profile);
                        }
                        FilterResults results = new FilterResults();
                        results.values = matches;
                        results.count = matches.size();
                        return results;
                    }
                    @Override @SuppressWarnings("unchecked") protected void publishResults(CharSequence constraint, FilterResults results) {
                        visible = (List<ApiProfile>) results.values;
                        notifyDataSetChanged();
                    }
                };
            }
            @Override public View getView(int position, View convertView, android.view.ViewGroup parentView) {
                LinearLayout item = column();
                item.setPadding(dp(14), dp(10), dp(14), dp(9));
                item.setBackground(ripple(SURFACE, 6));
                ApiProfile profile = getItem(position);
                String titleText = profile == null ? "" : profile.getName().trim().isEmpty()
                    ? profile.getProvider() + " · " + profile.getModel() : profile.getName();
                TextView name = text(titleText, 12, TEXT);
                name.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                TextView details = text(profile == null ? "" : profile.getProvider() + "  ·  "
                    + profile.getModel() + "  ·  " + protocolShort(profile), 9, MUTED);
                item.addView(name);
                item.addView(details, spaced(3, 0));
                return item;
            }
        };
        list.setAdapter(adapter);
        int listHeight = Math.min(Math.max(dp(210), getResources().getDisplayMetrics().heightPixels / 2), dp(430));
        panel.addView(list, new LinearLayout.LayoutParams(-1, listHeight));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { adapter.getFilter().filter(s); }
            @Override public void afterTextChanged(Editable value) {}
        });
        AlertDialog dialog = new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setView(panel).setNegativeButton("关闭", null).create();
        profileBrowserDialog = dialog;
        list.setOnItemClickListener((parentView, view, position, id) -> {
            ApiProfile selected = adapter.getItem(position);
            if (selected == null) return;
            switchSavedProfile(selected);
            dialog.dismiss();
            Toast.makeText(this, "已载入「" + selected.getName() + "」", Toast.LENGTH_SHORT).show();
        });
        dialog.show();
        dialog.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(42), dp(430)), -2);
    }

    private void beginNewProfile() { beginNewProfile(true); }

    private void beginNewProfile(boolean announce) {
        String provider = ApiProfile.PROVIDER_OPENAI;
        ApiProfile draft = new ApiProfile("", "", provider,
            ApiProfile.presetBaseUrl(provider), ApiProfile.presetModel(provider), 0.7f,
            ApiProfile.DEFAULT_MAX_INPUT_TOKENS, ApiProfile.DEFAULT_MAX_OUTPUT_TOKENS,
            ApiProfile.THINKING_AUTO, ApiProfile.PROTOCOL_CHAT_COMPLETIONS);
        editingProfileId = draft.getId();
        loadProfileIntoForm(draft);
        pageScroll.smoothScrollTo(0, 0);
        if (announce) Toast.makeText(this, "填写配置后保存，即可加入模型配置库", Toast.LENGTH_SHORT).show();
    }

    private void loadProfileIntoForm(ApiProfile profile) {
        loadingProfile = true;
        editingProfileId = profile.getId();
        lastProvider = profile.getProvider();
        profileNameField.setText(profile.getName());
        providerField.setSelection(indexOf(profile.getProvider()));
        urlField.setText(profile.getBaseUrl());
        modelField.setText(profile.getModel());
        selectedProtocol = profile.getProtocol();
        selectSpinnerValue(protocolField, PROTOCOLS, selectedProtocol);
        maxInputTokensField.setText(String.valueOf(profile.getMaxInputTokens()));
        maxTokensField.setText(String.valueOf(profile.getMaxTokens()));
        temperatureField.setProgress(Math.round(profile.getTemperature() * 100f));
        selectSpinnerValue(thinkingField, THINKING_VALUES, profile.getThinkingStrength());
        keyField.setText("");
        boolean hasKey = config.hasSavedKey(profile.getId());
        keyField.setHint(hasKey ? "已加密保存 · 留空以继续使用" : "粘贴 API Key");
        clearSavedKey.setChecked(false);
        clearSavedKey.setVisibility(hasKey ? View.VISIBLE : View.GONE);
        allowHttp.setChecked(!profile.usesHttps() && config.isHttpAllowed(profile.getId()));
        updateHttpVisibility();
        updateActiveProfileLabel(profile);
        loadingProfile = false;
    }

    private void deleteCurrentProfile() {
        boolean saved = false;
        for (ApiProfile profile : config.listProfiles()) if (profile.getId().equals(editingProfileId)) { saved = true; break; }
        if (!saved) {
            Toast.makeText(this, "当前配置尚未保存", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("删除模型配置")
            .setMessage("将删除「" + activeProfileLabel.getText() + "」及其设备上加密保存的密钥。")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除", (dialog, which) -> {
                try {
                    config.deleteProfile(editingProfileId);
                    if (config.listProfiles().isEmpty()) beginNewProfile();
                    else {
                        ApiProfile next = config.readProfile();
                        editingProfileId = next.getId();
                        loadProfileIntoForm(next);
                    }
                    Toast.makeText(this, "配置已删除", Toast.LENGTH_SHORT).show();
                } catch (Exception exception) {
                    error(exception.getMessage());
                }
            }).show();
    }

    private void addProviderPicker(LinearLayout parent) {
        LinearLayout card = column();
        card.setPadding(dp(14), dp(11), dp(14), dp(10));
        card.setBackground(round(SURFACE, 17, LINE, 1));
        LinearLayout caption = row();
        caption.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = text("服务商", 10, MUTED);
        label.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        caption.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        caption.addView(text("预设可随时自定义", 9, QUIET));
        card.addView(caption);

        providerField = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, PROVIDERS) {
            @Override public View getView(int position, View convertView, android.view.ViewGroup parentView) {
                TextView item = (TextView) super.getView(position, convertView, parentView);
                item.setTextColor(TEXT);
                item.setTextSize(14);
                item.setPadding(dp(4), dp(8), dp(4), dp(8));
                return item;
            }
            @Override public View getDropDownView(int position, View convertView, android.view.ViewGroup parentView) {
                TextView item = (TextView) super.getDropDownView(position, convertView, parentView);
                item.setTextColor(TEXT);
                item.setTextSize(13);
                item.setPadding(dp(15), dp(12), dp(15), dp(12));
                item.setBackgroundColor(SURFACE);
                return item;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        providerField.setAdapter(adapter);
        ApiProfile saved = config.readProfile();
        lastProvider = saved.getProvider();
        providerField.setSelection(indexOf(saved.getProvider()));
        providerField.setPopupBackgroundDrawable(round(SURFACE, 14, LINE, 1));
        LinearLayout.LayoutParams spinnerLp = new LinearLayout.LayoutParams(-1, dp(48));
        spinnerLp.topMargin = dp(4);
        card.addView(providerField, spinnerLp);
        parent.addView(card, new LinearLayout.LayoutParams(-1, -2));

        providerField.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parentView, View view, int position, long id) {
                String selected = PROVIDERS[position];
                if (loadingProfile || selected.equals(lastProvider)) return;
                lastProvider = selected;
                if (ApiProfile.PROVIDER_CUSTOM.equals(selected)) {
                    urlField.setText("");
                    modelField.setText("");
                } else {
                    urlField.setText(ApiProfile.presetBaseUrl(selected));
                    modelField.setText(ApiProfile.presetModel(selected));
                }
                if (ApiProfile.PROVIDER_ANTHROPIC.equals(selected)) {
                    selectedProtocol = ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES;
                    selectSpinnerValue(protocolField, PROTOCOLS, selectedProtocol);
                } else if (ApiProfile.PROVIDER_GEMINI.equals(selected)) {
                    selectedProtocol = ApiProfile.PROTOCOL_GEMINI;
                    selectSpinnerValue(protocolField, PROTOCOLS, selectedProtocol);
                } else if (ApiProfile.PROVIDER_OPENAI.equals(selected)
                    || ApiProfile.PROVIDER_DEEPSEEK.equals(selected)
                    || ApiProfile.PROVIDER_OPENROUTER.equals(selected)
                    || ApiProfile.PROVIDER_OLLAMA.equals(selected)) {
                    selectedProtocol = ApiProfile.PROTOCOL_CHAT_COMPLETIONS;
                    selectSpinnerValue(protocolField, PROTOCOLS, selectedProtocol);
                }
                updateHttpVisibility();
            }
            @Override public void onNothingSelected(AdapterView<?> parentView) {}
        });
    }

    private void addProtocolPicker(LinearLayout parent) {
        LinearLayout card = column();
        card.setPadding(dp(14), dp(11), dp(14), dp(10));
        card.setBackground(round(SURFACE, 17, LINE, 1));
        TextView title = text("接口协议", 10, MUTED);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        card.addView(title);
        protocolField = styledSpinner(PROTOCOLS, 0);
        card.addView(protocolField, spaced(2, 0));
        protocolField.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parentView, View view, int position, long id) {
                if (position >= 0 && position < PROTOCOLS.length) selectedProtocol = PROTOCOLS[position];
            }
            @Override public void onNothingSelected(AdapterView<?> parentView) {}
        });
        ApiProfile saved = config.readProfile();
        selectedProtocol = saved.getProtocol();
        selectSpinnerValue(protocolField, PROTOCOLS, selectedProtocol);
        TextView note = text("Chat Completions · Responses · Anthropic Messages · Gemini GenerateContent", 9, QUIET);
        note.setLineSpacing(dp(2), 1f);
        card.addView(note, spaced(3, 0));
        parent.addView(card, new LinearLayout.LayoutParams(-1, -2));
    }

    private Spinner styledSpinner(String[] values, int selectedIndex) {
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, values) {
            @Override public View getView(int position, View convertView, android.view.ViewGroup parentView) {
                TextView item = (TextView) super.getView(position, convertView, parentView);
                item.setTextColor(TEXT);
                item.setTextSize(13);
                item.setPadding(dp(4), dp(7), dp(4), dp(7));
                return item;
            }
            @Override public View getDropDownView(int position, View convertView, android.view.ViewGroup parentView) {
                TextView item = (TextView) super.getDropDownView(position, convertView, parentView);
                item.setTextColor(TEXT);
                item.setTextSize(12);
                item.setPadding(dp(14), dp(12), dp(14), dp(12));
                item.setBackgroundColor(SURFACE);
                return item;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(Math.max(0, Math.min(selectedIndex, values.length - 1)));
        spinner.setPopupBackgroundDrawable(round(SURFACE, 14, LINE, 1));
        return spinner;
    }

    private void selectSpinnerValue(Spinner spinner, String[] values, String value) {
        if (spinner == null) return;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(value)) { spinner.setSelection(i); return; }
        }
        spinner.setSelection(0);
    }

    private void addConnectionCard(LinearLayout parent) {
        LinearLayout card = column();
        card.setPadding(dp(14), dp(14), dp(14), dp(13));
        card.setBackground(round(SURFACE, 18, LINE, 1));
        ApiProfile saved = config.readProfile();
        fieldLabel(card, "配置名称", "用于在已保存配置中搜索和识别");
        profileNameField = edit(saved.getName(), "例如：工作用 Claude", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        card.addView(profileNameField, spaced(7, 13));
        fieldLabel(card, "API 地址", "Base URL 或兼容 API 前缀");
        urlField = edit(saved.getBaseUrl(), "https://api.example.com/v1", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        card.addView(urlField, spaced(7, 13));
        TextView endpointHint = text("获取模型：GET  {地址}/models", 9, QUIET);
        endpointHint.setLetterSpacing(0.015f);
        card.addView(endpointHint, spaced(0, 14));

        LinearLayout modelLabel = row();
        modelLabel.setGravity(Gravity.CENTER_VERTICAL);
        TextView modelTitle = text("模型 ID", 11, TEXT);
        modelTitle.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        modelLabel.addView(modelTitle, new LinearLayout.LayoutParams(0, -2, 1));
        TextView direct = text("可手动输入", 9, QUIET);
        modelLabel.addView(direct);
        card.addView(modelLabel);

        LinearLayout modelRow = row();
        modelRow.setGravity(Gravity.CENTER_VERTICAL);
        modelField = edit(saved.getModel(), "先获取，或输入模型 ID", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        modelField.setImeOptions(EditorInfo.IME_ACTION_DONE);
        modelRow.addView(modelField, new LinearLayout.LayoutParams(0, dp(49), 1));
        fetchButton = text("⌕  获取模型", 10, LIME);
        fetchButton.setGravity(Gravity.CENTER);
        fetchButton.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        fetchButton.setPadding(dp(9), dp(8), dp(9), dp(8));
        fetchButton.setBackground(ripple(SURFACE_ALT, 13, LINE, 1));
        fetchButton.setClickable(true);
        fetchButton.setFocusable(true);
        fetchButton.setOnClickListener(v -> {
            if (requestInProgress) cancelActiveRequest();
            else fetchModels();
        });
        LinearLayout.LayoutParams fetchLp = new LinearLayout.LayoutParams(dp(112), dp(48));
        fetchLp.leftMargin = dp(7);
        modelRow.addView(fetchButton, fetchLp);
        card.addView(modelRow, spaced(7, 3));

        TextView modelHint = text("使用地址和当前密钥读取服务商公开的模型目录", 9, QUIET);
        card.addView(modelHint, spaced(0, 14));

        View divider = new View(this);
        divider.setBackgroundColor(LINE);
        card.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        LinearLayout keyHeader = row();
        keyHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView keyTitle = text("API 密钥", 11, TEXT);
        keyTitle.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        keyHeader.addView(keyTitle, new LinearLayout.LayoutParams(0, -2, 1));
        TextView secure = text("◈  Keystore 加密", 9, LIME);
        keyHeader.addView(secure);
        card.addView(keyHeader, spaced(13, 4));

        LinearLayout keyRow = row();
        keyRow.setGravity(Gravity.CENTER_VERTICAL);
        keyField = edit("", config.hasSavedKey() ? "已加密保存 · 留空以继续使用" : "粘贴 API Key", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyField.setSingleLine(true);
        keyField.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        keyField.setSaveEnabled(false);
        keyField.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        keyField.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        keyRow.addView(keyField, new LinearLayout.LayoutParams(0, dp(49), 1));
        TextView visibility = text("显示", 10, MUTED);
        visibility.setGravity(Gravity.CENTER);
        visibility.setPadding(dp(10), dp(12), dp(2), dp(12));
        visibility.setOnClickListener(v -> {
            int selection = keyField.getSelectionStart();
            tokenVisible = !tokenVisible;
            keyField.setTransformationMethod(tokenVisible ? null : android.text.method.PasswordTransformationMethod.getInstance());
            visibility.setText(tokenVisible ? "隐藏" : "显示");
            keyField.setSelection(Math.max(0, Math.min(selection, keyField.length())));
        });
        keyRow.addView(visibility);
        card.addView(keyRow, spaced(6, 2));

        clearSavedKey = new CheckBox(this);
        clearSavedKey.setText("移除设备上已加密保存的密钥");
        clearSavedKey.setTextColor(MUTED);
        clearSavedKey.setTextSize(10);
        clearSavedKey.setButtonTintList(ColorStateList.valueOf(LIME));
        clearSavedKey.setVisibility(config.hasSavedKey() ? View.VISIBLE : View.GONE);
        card.addView(clearSavedKey, spaced(4, 0));
        TextView keyNote = text("留空时仅沿用与此 API 地址绑定的已保存密钥。", 9, QUIET);
        card.addView(keyNote, spaced(4, 0));
        parent.addView(card, new LinearLayout.LayoutParams(-1, -2));
    }

    private void addGenerationCard(LinearLayout parent) {
        LinearLayout card = column();
        card.setPadding(dp(14), dp(14), dp(14), dp(13));
        card.setBackground(round(SURFACE, 18, LINE, 1));
        ApiProfile saved = config.readProfile();

        TextView inputTitle = text("最大输入上下文 tokens", 11, TEXT);
        inputTitle.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        card.addView(inputTitle);
        maxInputTokensField = edit(String.valueOf(saved.getMaxInputTokens()), "128000", InputType.TYPE_CLASS_NUMBER);
        card.addView(maxInputTokensField, spaced(7, 2));
        TextView inputHint = text("本机按文本长度估算预算并拦截超限输入；API 协议没有通用输入上限字段。", 9, MUTED);
        inputHint.setLineSpacing(dp(2), 1f);
        card.addView(inputHint, spaced(2, 13));

        TextView outputTitle = text("最大输出 tokens", 11, TEXT);
        outputTitle.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        card.addView(outputTitle);
        maxTokensField = edit(String.valueOf(saved.getMaxTokens()), "2048", InputType.TYPE_CLASS_NUMBER);
        card.addView(maxTokensField, spaced(7, 13));

        TextView thinkingTitle = text("思考强度", 11, TEXT);
        thinkingTitle.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        card.addView(thinkingTitle);
        thinkingField = styledSpinner(THINKING_LEVELS, thinkingIndex(saved.getThinkingStrength()));
        card.addView(thinkingField, spaced(2, 3));
        TextView thinkingHint = text("自动使用模型默认值；其它等级会映射为当前协议支持的推理参数。", 9, MUTED);
        thinkingHint.setLineSpacing(dp(2), 1f);
        card.addView(thinkingHint, spaced(1, 13));

        LinearLayout tempHeader = row();
        tempHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView tempTitle = text("Temperature", 11, TEXT);
        tempTitle.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tempHeader.addView(tempTitle, new LinearLayout.LayoutParams(0, -2, 1));
        temperatureValue = text(formatTemperature(saved.getTemperature()), 12, LIME);
        temperatureValue.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tempHeader.addView(temperatureValue);
        card.addView(tempHeader);
        TextView tempHint = text("低一些更稳定，高一些更有创意", 9, MUTED);
        card.addView(tempHint, spaced(2, 2));
        temperatureField = new SeekBar(this);
        temperatureField.setMax(200);
        temperatureField.setProgress(Math.round(saved.getTemperature() * 100f));
        temperatureField.setProgressTintList(ColorStateList.valueOf(LIME));
        temperatureField.setThumbTintList(ColorStateList.valueOf(LIME));
        temperatureField.setProgressBackgroundTintList(ColorStateList.valueOf(LINE));
        temperatureField.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                temperatureValue.setText(formatTemperature(progress / 100f));
                if (fromUser) temperatureValue.animate().scaleX(1.12f).scaleY(1.12f).setDuration(80)
                    .withEndAction(() -> temperatureValue.animate().scaleX(1f).scaleY(1f).setDuration(100).start()).start();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(-1, dp(44));
        seekLp.topMargin = dp(2);
        card.addView(temperatureField, seekLp);
        parent.addView(card, new LinearLayout.LayoutParams(-1, -2));
    }

    private int thinkingIndex(String value) {
        for (int i = 0; i < THINKING_VALUES.length; i++) if (THINKING_VALUES[i].equals(value)) return i;
        return 0;
    }


    private void fieldLabel(LinearLayout parent, String title, String subtitle) {
        TextView label = text(title, 11, TEXT);
        label.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        parent.addView(label);
        TextView hint = text(subtitle, 9, MUTED);
        parent.addView(hint, spaced(2, 0));
    }

    private void updateHttpVisibility() {
        if (urlField == null || allowHttp == null) return;
        String value = urlField.getText().toString().trim();
        boolean http = value.regionMatches(true, 0, "http://", 0, 7);
        allowHttp.setVisibility(http ? View.VISIBLE : View.GONE);
        allowHttp.setEnabled(BuildConfig.DEBUG);
        if (http && !BuildConfig.DEBUG) {
            allowHttp.setText("正式版仅支持 HTTPS；本地 HTTP 仅在 debug 构建中开放");
        } else {
            allowHttp.setText("我确认本地 HTTP 会明文传输提示词和 API Key，仅用于可信的本机或局域网服务");
        }
        if (!http) allowHttp.setChecked(false);
    }

    private ApiProfile readForm(boolean modelDiscovery) {
        int selection = providerField.getSelectedItemPosition();
        String provider = selection >= 0 && selection < PROVIDERS.length
            ? PROVIDERS[selection] : ApiProfile.PROVIDER_CUSTOM;
        String model = modelField.getText().toString().trim();
        if (model.isEmpty() && modelDiscovery) model = "model-directory-preview";
        int protocolPosition = protocolField.getSelectedItemPosition();
        selectedProtocol = PROTOCOLS[Math.max(0, Math.min(protocolPosition, PROTOCOLS.length - 1))];
        return new ApiProfile(editingProfileId,
            profileNameField.getText().toString().trim(), provider,
            urlField.getText().toString(), model,
            temperatureField.getProgress() / 100f,
            Integer.parseInt(maxInputTokensField.getText().toString().trim()),
            Integer.parseInt(maxTokensField.getText().toString().trim()),
            THINKING_VALUES[Math.max(0, Math.min(thinkingField.getSelectedItemPosition(), THINKING_VALUES.length - 1))],
            selectedProtocol);
    }

    private String effectiveKey(ApiProfile profile) {
        String typed = keyField.getText().toString().trim();
        if (!typed.isEmpty()) return typed;
        if (clearSavedKey != null && clearSavedKey.isChecked()) return "";
        for (ApiProfile stored : config.listProfiles()) {
            if (stored.getId().equals(profile.getId()) && stored.getBaseUrl().equals(profile.getBaseUrl())) {
                return config.readKey(profile.getId());
            }
        }
        return "";
    }

    private void testApi() {
        hideKeyboard();
        final ApiProfile profile;
        final String token;
        try {
            profile = readForm(false);
            token = effectiveKey(profile);
            ApiConfigStore.validateKey(token);
            requireHttpConsent(profile);
        } catch (Exception exception) {
            error(exception.getMessage());
            return;
        }
        if (requestInProgress) return;
        final boolean testedAllowHttp = profile.usesHttps() || allowHttp.isChecked();
        final boolean testedClearKey = clearSavedKey != null && clearSavedKey.isChecked() && token.isEmpty();
        setBusy(true, "正在测试连接…");
        final OpenAiCompatibleClient.Call call = new OpenAiCompatibleClient.Call();
        activeCall = call;
        executor.execute(() -> {
            try {
                String answer = OpenAiCompatibleClient.generate(profile, token,
                    "请用一个字回复：好", PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0), call);
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (activeCall == call) activeCall = null;
                    setBusy(false, null);
                    if (call.isCancelled()) return;
                    new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                        .setTitle("连接成功  ·  " + shortProtocol(profile))
                        .setMessage("服务已使用「" + profile.getModel() + "」返回有效内容。\n\n模型响应：\n"
                            + (answer.length() > 760 ? answer.substring(0, 760) + "…" : answer))
                        .setPositiveButton("保存并启用 AI", (d, w) -> saveTestedProfile(profile, token, testedAllowHttp, testedClearKey))
                        .setNegativeButton("稍后保存", null)
                        .show();
                });
            } catch (Exception exception) {
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (activeCall == call) activeCall = null;
                    setBusy(false, null);
                    if (call.isCancelled()) return;
                    error(exception.getMessage() == null ? "连接失败，请检查网络和 API 配置。" : exception.getMessage());
                });
            }
        });
    }

    private void fetchModels() {
        if (requestInProgress) return;
        hideKeyboard();
        final ApiProfile profile;
        final String token;
        try {
            profile = readForm(true);
            token = effectiveKey(profile);
            ApiConfigStore.validateKey(token);
            requireHttpConsent(profile);
        } catch (Exception exception) {
            error(exception.getMessage());
            return;
        }
        setBusy(true, "正在获取…");
        final OpenAiCompatibleClient.Call call = new OpenAiCompatibleClient.Call();
        activeCall = call;
        executor.execute(() -> {
            try {
                List<String> models = OpenAiCompatibleClient.fetchModels(profile, token, call);
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (activeCall == call) activeCall = null;
                    setBusy(false, null);
                    if (call.isCancelled()) return;
                    Toast.makeText(this, "读取到 " + models.size() + " 个模型", Toast.LENGTH_SHORT).show();
                    showModelCatalog(models);
                });
            } catch (Exception exception) {
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (activeCall == call) activeCall = null;
                    setBusy(false, null);
                    if (call.isCancelled()) return;
                    error(exception.getMessage() == null ? "读取模型目录失败，请检查地址和密钥。" : exception.getMessage());
                });
            }
        });
    }

    private void requireHttpConsent(ApiProfile profile) {
        if (profile.usesHttps()) return;
        if (!BuildConfig.DEBUG) {
            throw new IllegalArgumentException("正式版仅支持 HTTPS；本地 HTTP 仅在 debug 构建中开放。");
        }
        if (!profile.isHttpHostLocalOrPrivate()) {
            throw new IllegalArgumentException("明文 HTTP 仅允许 localhost、.local 或私有网段地址，请改用 HTTPS 或本机/局域网服务。");
        }
        if (allowHttp == null || !allowHttp.isChecked()) {
            throw new IllegalArgumentException("本地 HTTP 服务需要先勾选连接确认。");
        }
    }

    private void showModelCatalog(List<String> models) {
        LinearLayout panel = column();
        panel.setPadding(dp(18), dp(12), dp(18), dp(5));
        panel.setBackgroundColor(SURFACE);
        LinearLayout heading = row();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("选择模型", 17, TEXT);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView count = text(models.size() + " AVAILABLE", 8, LIME);
        count.setLetterSpacing(0.08f);
        heading.addView(count);
        panel.addView(heading);
        TextView helper = text("选择后会填入模型 ID，你也可以继续手动编辑。", 10, MUTED);
        panel.addView(helper, spaced(4, 9));
        EditText search = edit("", "搜索模型 ID", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        panel.addView(search, spaced(0, 8));
        ListView list = new ListView(this);
        list.setDivider(new ColorDrawable(LINE));
        list.setDividerHeight(dp(1));
        list.setCacheColorHint(Color.TRANSPARENT);
        list.setBackground(round(BG, 13, LINE, 1));
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, models) {
            @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
                TextView item = (TextView) super.getView(position, convertView, parent);
                item.setTextColor(TEXT);
                item.setTextSize(12);
                item.setGravity(Gravity.CENTER_VERTICAL);
                item.setPadding(dp(14), dp(5), dp(14), dp(5));
                item.setMinHeight(dp(48));
                item.setBackground(ripple(SURFACE, 6));
                return item;
            }
        };
        list.setAdapter(adapter);
        int modelRows = Math.min(models.size(), 7);
        int screenLimit = Math.max(dp(150), (int) (getResources().getDisplayMetrics().heightPixels * 0.46f));
        int listHeight = Math.min(screenLimit, dp(Math.max(96, modelRows * 54)));
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(-1, listHeight);
        panel.addView(list, listLp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { adapter.getFilter().filter(s); }
            @Override public void afterTextChanged(Editable value) {}
        });
        AlertDialog dialog = new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setView(panel)
            .setNegativeButton("关闭", null)
            .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            String selected = adapter.getItem(position);
            if (selected != null) {
                modelField.setText(selected);
                modelField.setSelection(modelField.length());
                modelField.animate().scaleX(1.015f).scaleY(1.015f).setDuration(90)
                    .withEndAction(() -> modelField.animate().scaleX(1f).scaleY(1f).setDuration(110).start()).start();
                dialog.dismiss();
                Toast.makeText(this, "已选择 " + selected, Toast.LENGTH_SHORT).show();
            }
        });
        dialog.show();
        dialog.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(42), dp(430)), -2);
    }

    private void saveTestedProfile(ApiProfile profile, String token, boolean allowHttpForTestedProfile, boolean clearSavedToken) {
        try {
            config.save(profile, token, clearSavedToken, allowHttpForTestedProfile);
            config.setOnlineEnabled(true);
            showSavedProfile();
        } catch (Exception exception) {
            error(exception.getMessage() == null ? "配置保存失败。" : exception.getMessage());
        }
    }

    private void saveAndEnable() {
        hideKeyboard();
        try {
            ApiProfile profile = readForm(false);
            String replacement = keyField.getText().toString();
            boolean clearKey = clearSavedKey != null && clearSavedKey.isChecked();
            if (clearKey && !replacement.trim().isEmpty()) {
                throw new IllegalArgumentException("请清空密钥输入框，再选择移除旧密钥。");
            }
            requireHttpConsent(profile);
            config.save(profile, replacement, clearKey, allowHttp.isChecked());
            config.setOnlineEnabled(true);
            showSavedProfile();
        } catch (Exception exception) {
            error(exception.getMessage() == null ? "保存失败，请检查 API 配置。" : exception.getMessage());
        }
    }

    private void showSavedProfile() {
        loadProfileIntoForm(config.readProfile());
        hideKeyboard();
        pageScroll.smoothScrollTo(0, 0);
        Toast.makeText(this, "已保存并启用，可在配置列表中继续切换或编辑", Toast.LENGTH_SHORT).show();
    }

    private void cancelActiveRequest() {
        if (activeCall == null) return;
        activeCall.cancel();
        if (testButton != null) {
            testButton.setEnabled(false);
            testButton.setText("正在取消…");
        }
        if (fetchButton != null) {
            fetchButton.setEnabled(false);
            fetchButton.setText("正在取消…");
        }
    }

    private void setBusy(boolean busy, String message) {
        requestInProgress = busy;
        providerField.setEnabled(!busy);
        protocolField.setEnabled(!busy);
        profileNameField.setEnabled(!busy);
        urlField.setEnabled(!busy);
        modelField.setEnabled(!busy);
        keyField.setEnabled(!busy);
        maxInputTokensField.setEnabled(!busy);
        maxTokensField.setEnabled(!busy);
        thinkingField.setEnabled(!busy);
        temperatureField.setEnabled(!busy);
        allowHttp.setEnabled(!busy);
        browseProfilesButton.setEnabled(!busy);
        newProfileButton.setEnabled(!busy);
        if (deleteProfileButton != null) deleteProfileButton.setEnabled(!busy && isPersistedProfile(editingProfileId));
        if (clearSavedKey != null) clearSavedKey.setEnabled(!busy);
        testButton.setEnabled(true);
        saveButton.setEnabled(!busy);
        fetchButton.setEnabled(true);
        fetchButton.setText(busy ? "× 取消请求" : "⌕  获取模型");
        fetchButton.setTextColor(busy ? MUTED : LIME);
        testButton.setText(busy ? "×  取消请求" : "连接测试");
        testButton.setTextColor(busy ? LIME : TEXT);
        testButton.setContentDescription(busy ? "取消当前请求" : "连接测试");
        fetchButton.setContentDescription(busy ? "取消当前请求" : "获取模型");
        saveButton.setAlpha(busy ? 0.55f : 1f);
    }

    private boolean isPersistedProfile(String profileId) {
        for (ApiProfile profile : config.listProfiles()) if (profile.getId().equals(profileId)) return true;
        return false;
    }

    private void playEntrance(LinearLayout content) {
        content.setAlpha(1f);
        content.setTranslationY(0f);
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            child.setAlpha(0f);
            child.setTranslationY(dp(5));
            child.animate().alpha(1f).translationY(0f)
                .setStartDelay(Math.min(20L * i, 120L)).setDuration(180).start();
        }
    }

    private void error(String message) {
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("检查一下配置")
            .setMessage(message == null ? "请检查 API 配置。" : message)
            .setPositiveButton("知道了", null)
            .show();
    }

    private int indexOf(String provider) {
        for (int i = 0; i < PROVIDERS.length; i++) if (PROVIDERS[i].equals(provider)) return i;
        return Arrays.asList(PROVIDERS).indexOf(ApiProfile.PROVIDER_CUSTOM);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() { return new LinearLayout(this); }

    private TextView text(CharSequence value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private EditText edit(String value, String hint, int type) {
        EditText field = new EditText(this);
        field.setText(value);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setMinimumHeight(dp(48));
        field.setMinHeight(dp(48));
        field.setTextSize(12);
        field.setTextColor(TEXT);
        field.setHintTextColor(QUIET);
        field.setPadding(dp(13), 0, dp(13), 0);
        field.setInputType(type);
        field.setBackground(round(SURFACE_ALT, 12, LINE, 1));
        return field;
    }

    private TextView action(String title, boolean primary) {
        TextView button = text(title, 13, primary ? BG : TEXT);
        button.setGravity(Gravity.CENTER);
        button.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        button.setBackground(ripple(primary ? LIME : SURFACE_ALT, 15, primary ? LIME : LINE, 1));
        button.setClickable(true);
        button.setFocusable(true);
        button.setElevation(dp(primary ? 2 : 0));
        return button;
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(getWindow().getDecorView().getWindowToken(), 0);
    }

    private LinearLayout.LayoutParams spaced(int top, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        lp.bottomMargin = dp(bottom);
        return lp;
    }

    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }

    private GradientDrawable round(int fill, int radius, int stroke, int width) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(dp(radius));
        if (width > 0) bg.setStroke(dp(width), stroke);
        return bg;
    }

    private android.graphics.drawable.Drawable ripple(int color, int radius) {
        return ripple(color, radius, 0, 0);
    }

    private android.graphics.drawable.Drawable ripple(int color, int radius, int stroke, int width) {
        return new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(Color.rgb(66, 81, 68)),
            round(color, radius, stroke, width), round(Color.WHITE, radius, 0, 0));
    }

    private static String formatTemperature(float value) { return String.format(Locale.US, "%.2f", value); }
    private static String shortProtocol(ApiProfile profile) { return protocolShort(profile); }
    private static String protocolShort(ApiProfile profile) {
        if (profile.usesResponsesProtocol()) return "Responses";
        if (profile.usesAnthropicProtocol()) return "Anthropic Messages";
        if (profile.usesGeminiProtocol()) return "Gemini GenerateContent";
        return "Chat Completions";
    }

    @Override protected void onDestroy() {
        if (activeCall != null) activeCall.cancel();
        if (profileBrowserDialog != null) profileBrowserDialog.dismiss();
        executor.shutdownNow();
        super.onDestroy();
    }
}
