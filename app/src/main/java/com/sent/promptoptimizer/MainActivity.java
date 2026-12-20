package com.sent.promptoptimizer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A complete, offline-first, native Android prompt-writing companion. */
public final class MainActivity extends Activity {
    private static final int BG = Color.rgb(14, 18, 16);
    private static final int SURFACE = Color.rgb(23, 29, 25);
    private static final int SURFACE_ALT = Color.rgb(29, 37, 31);
    private static final int LINE = Color.rgb(48, 59, 50);
    private static final int LIME = Color.rgb(201, 244, 139);
    private static final int TEXT = Color.rgb(237, 239, 230);
    private static final int MUTED = Color.rgb(147, 159, 145);
    private static final int QUIET = Color.rgb(100, 114, 100);
    private static final String STATE_INPUT = "main_input_draft";
    private static final String STATE_SCENARIO = "main_selected_scenario";
    private static final String STATE_STYLE = "main_selected_style";
    private static final String STATE_OUTPUT = "main_current_output";
    private static final String STATE_RESULT_VISIBLE = "main_result_visible";
    private static final String STATE_RESULT_LABEL = "main_result_label";
    private static final String STATE_INPUT_SELECTION_START = "main_input_selection_start";
    private static final String STATE_INPUT_SELECTION_END = "main_input_selection_end";
    private static final String STATE_SCROLL_Y = "main_scroll_y";
    private static final int MAX_SAVED_OUTPUT_CHARS = 100000;

    private EditText input;
    private TextView counter;
    private TextView clearInputButton;
    private TextView optimizeButton;
    private TextView copyButton;
    private TextView resultText;
    private TextView modeButton;
    private TextView privacyNotice;
    private LinearLayout resultCard;
    private LinearLayout scrollContent;
    private LinearLayout styleCards;
    private final List<LinearLayout> styleOptionCards = new ArrayList<>();
    private ScrollView pageScroll;
    private HistoryRepository history;
    private ApiConfigStore apiConfig;
    private final ExecutorService apiExecutor = Executors.newSingleThreadExecutor();
    private final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private AlertDialog activeDialog;
    private final List<TextView> scenarioChips = new ArrayList<>();
    private int selectedScenario;
    private int selectedStyle;
    private String currentOutput = "";
    private boolean renderScheduled;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        apiConfig = new ApiConfigStore(getApplicationContext());
        history = new HistoryRepository(getApplicationContext());
        if (savedInstanceState != null) {
            selectedScenario = validIndex(savedInstanceState.getInt(STATE_SCENARIO, 0), PromptOptimizer.getScenarios().size());
            selectedStyle = validIndex(savedInstanceState.getInt(STATE_STYLE, 0), PromptOptimizer.getStyles().size());
            currentOutput = savedInstanceState.getString(STATE_OUTPUT, "");
        }
        setContentView(buildPage());
        if (savedInstanceState != null) restoreSavedState(savedInstanceState);
    }

    private View buildPage() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        pageScroll = new ScrollView(this);
        pageScroll.setClipToPadding(false);
        pageScroll.setFillViewport(false);
        pageScroll.setVerticalScrollBarEnabled(false);
        pageScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        pageScroll.setBackgroundColor(BG);

        scrollContent = column();
        scrollContent.setPadding(dp(23), dp(9), dp(23), dp(28));
        pageScroll.addView(scrollContent, new ScrollView.LayoutParams(-1, -2));

        buildHeader();
        buildHero();
        buildInput();
        buildScenarios();
        buildStyles();
        buildOptimizeAction();
        buildResult();

        root.addView(pageScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        buildBottomBar(root);
        playMainEntrance();
        return root;
    }

    private void playMainEntrance() {
        scrollContent.setAlpha(1f);
        scrollContent.setTranslationY(0f);
        for (int i = 0; i < scrollContent.getChildCount(); i++) {
            View child = scrollContent.getChildAt(i);
            child.setAlpha(0f);
            child.setTranslationY(dp(5));
            child.animate().alpha(1f).translationY(0f)
                .setStartDelay(Math.min(18L * i, 110L)).setDuration(180).start();
        }
    }

    private void buildHeader() {
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout brand = row();
        brand.setGravity(Gravity.CENTER_VERTICAL);

        TextView mark = text("✳", 22, LIME);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(rounded(SURFACE_ALT, 13, LINE, 1));
        brand.addView(mark, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout titles = column();
        titles.setPadding(dp(11), 0, 0, 0);
        TextView name = text("PROMPT NOTES", 11, TEXT);
        name.setLetterSpacing(0.15f);
        name.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        TextView subname = text("提示词优化器", 11, MUTED);
        LinearLayout.LayoutParams top = new LinearLayout.LayoutParams(-2, -2);
        top.bottomMargin = dp(3);
        titles.addView(name, top);
        titles.addView(subname, new LinearLayout.LayoutParams(-2, -2));
        brand.addView(titles, new LinearLayout.LayoutParams(-2, -2));
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));

        modeButton = text("●  离线模式", 10, MUTED);
        modeButton.setPadding(dp(8), dp(8), dp(8), dp(8));
        modeButton.setBackground(ripple(SURFACE, 20, LINE, 1));
        modeButton.setClickable(true);
        modeButton.setFocusable(true);
        modeButton.setOnClickListener(v -> showModelModeOptions());
        header.addView(modeButton);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(5);
        lp.bottomMargin = dp(32);
        scrollContent.addView(header, lp);
    }

    private void buildHero() {
        TextView eyebrow = text("WRITE BETTER PROMPTS", 10, LIME);
        eyebrow.setLetterSpacing(0.18f);
        eyebrow.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        scrollContent.addView(eyebrow, params(-1, -2, 0, 0, 0, 11));

        SpannableString heading = new SpannableString("让每个想法\n都成为好提示词。");
        int highlightAt = heading.toString().indexOf("好提示词");
        heading.setSpan(new ForegroundColorSpan(LIME), highlightAt,
            highlightAt + "好提示词。".length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView title = text(heading, 32, TEXT);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setLineSpacing(dp(4), 1f);
        scrollContent.addView(title, params(-1, -2, 0, 0, 0, 9));

        TextView subtitle = text("把一句简单想法，整理成清晰、完整、直接可用的指令。", 13, MUTED);
        subtitle.setLineSpacing(dp(4), 1f);
        scrollContent.addView(subtitle, params(-1, -2, 0, 0, 0, 25));
    }

    private void buildInput() {
        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = text("01   写下你的想法", 13, TEXT);
        heading.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        top.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        counter = text("0 / " + PromptOptimizer.MAX_INPUT_LENGTH, 10, QUIET);
        top.addView(counter);
        clearInputButton = text("清空", 10, MUTED);
        clearInputButton.setGravity(Gravity.CENTER);
        clearInputButton.setPadding(dp(8), dp(5), dp(2), dp(5));
        clearInputButton.setVisibility(View.INVISIBLE);
        clearInputButton.setContentDescription("清空输入");
        clearInputButton.setOnClickListener(v -> {
            input.setText("");
            input.requestFocus();
            InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (manager != null) manager.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        });
        top.addView(clearInputButton);
        scrollContent.addView(top, params(-1, -2, 0, 0, 0, 11));

        LinearLayout editorCard = column();
        editorCard.setBackground(rounded(SURFACE, 18, LINE, 1));
        input = new EditText(this);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(4);
        input.setMaxLines(7);
        input.setTextSize(15);
        input.setTextColor(TEXT);
        input.setHintTextColor(QUIET);
        input.setHint("例如：帮我制定一份适合零基础的 30 天英语学习计划…");
        input.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        input.setLineSpacing(dp(5), 1f);
        input.setIncludeFontPadding(true);
        input.setPadding(dp(16), dp(16), dp(16), dp(13));
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setSingleLine(false);
        input.setHorizontallyScrolling(false);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        boolean landscape = getResources().getConfiguration().orientation
            == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        int editorHeight = dp(landscape ? 116 : 156);
        input.setMinHeight(dp(landscape ? 108 : 144));
        input.setFilters(new android.text.InputFilter[]{(source, start, end, dest, dstart, dend) ->
            PromptText.filterToCodePointLimit(source, start, end, dest, dstart, dend,
                PromptOptimizer.MAX_INPUT_LENGTH)});
        editorCard.addView(input, new LinearLayout.LayoutParams(-1, editorHeight));
        scrollContent.addView(editorCard, params(-1, -2, 0, 0, 0, 23));
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                int length = PromptText.codePointCount(s);
                counter.setText(length + " / " + PromptOptimizer.MAX_INPUT_LENGTH);
                counter.setTextColor(length >= PromptOptimizer.MAX_INPUT_LENGTH - 100 ? LIME : QUIET);
                if (clearInputButton != null) {
                    clearInputButton.setVisibility(length == 0 ? View.INVISIBLE : View.VISIBLE);
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        input.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                optimize();
                return true;
            }
            return false;
        });
    }

    private void buildScenarios() {
        addSectionTitle("02", "选择使用场景", "帮助 AI 找准角色");
        LinearLayout grid = column();
        List<PromptOptimizer.Scenario> scenarios = PromptOptimizer.getScenarios();
        for (int line = 0; line < 2; line++) {
            LinearLayout cards = row();
            for (int column = 0; column < 3; column++) {
                final int index = line * 3 + column;
                PromptOptimizer.Scenario scenario = scenarios.get(index);
                TextView chip = chip(scenario.icon + "  " + scenario.name, index == selectedScenario, false);
                chip.setTextSize(11);
                chip.setPadding(dp(7), 0, dp(7), 0);
                chip.setOnClickListener(v -> {
                    selectedScenario = index;
                    refreshScenarioChips();
                });
                scenarioChips.add(chip);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(39), 1);
                if (column < 2) lp.rightMargin = dp(7);
                cards.addView(chip, lp);
            }
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(-1, dp(39));
            if (line > 0) lineLp.topMargin = dp(7);
            grid.addView(cards, lineLp);
        }
        scrollContent.addView(grid, params(-1, -2, 0, 12, 0, 22));
    }

    private void refreshScenarioChips() {
        for (int i = 0; i < scenarioChips.size(); i++) {
            boolean selected = i == selectedScenario;
            TextView view = scenarioChips.get(i);
            view.setTextColor(selected ? LIME : MUTED);
            view.setBackground(ripple(selected ? SURFACE_ALT : SURFACE, 22,
                selected ? LIME : LINE, 1));
            if (selected) {
                view.setScaleX(0.97f);
                view.setScaleY(0.97f);
                view.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
            }
        }
    }

    private void buildStyles() {
        addSectionTitle("03", "优化方向", "选最符合任务目标的一种方式");
        LinearLayout cards = row();
        styleCards = cards;
        styleOptionCards.clear();
        List<PromptOptimizer.Style> styles = PromptOptimizer.getStyles();
        for (int i = 0; i < styles.size(); i++) {
            final int index = i;
            PromptOptimizer.Style style = styles.get(i);
            LinearLayout card = column();
            card.setMinimumHeight(dp(110));
            card.setGravity(Gravity.TOP);
            card.setPadding(dp(10), dp(11), dp(9), dp(9));

            TextView icon = text(style.icon, 14, index == selectedStyle ? LIME : MUTED);
            icon.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(25), dp(24));
            iconLp.bottomMargin = dp(5);
            card.addView(icon, iconLp);

            TextView title = text(style.name, 11, index == selectedStyle ? TEXT : MUTED);
            title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            title.setMaxLines(1);
            card.addView(title);

            TextView desc = text(style.summary, 9, QUIET);
            desc.setMaxLines(3);
            desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
            desc.setLineSpacing(dp(2), 1f);
            LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(-1, -2);
            descLp.topMargin = dp(5);
            card.addView(desc, descLp);

            card.setTag(new TextView[]{icon, title});
            card.setContentDescription("优化方向：" + style.name + "。" + style.summary);
            card.setBackground(rounded(index == selectedStyle ? SURFACE_ALT : SURFACE, 13,
                index == selectedStyle ? LIME : LINE, 1));
            card.setClickable(true);
            card.setFocusable(true);
            card.setForeground(rippleOverlay(13));
            card.setOnClickListener(v -> {
                selectedStyle = index;
                refreshStyleCards();
            });
            styleOptionCards.add(card);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i < styles.size() - 1) cardLp.rightMargin = dp(5);
            cards.addView(card, cardLp);
        }
        scrollContent.addView(cards, params(-1, -2, 0, 12, 0, 23));
    }

    private void buildOptimizeAction() {
        privacyNotice = text("✳   离线处理，内容仅保存在此设备", 10, QUIET);
        privacyNotice.setGravity(Gravity.CENTER);
        scrollContent.addView(privacyNotice, params(-1, -2, 0, 0, 0, 15));
    }

    private void buildResult() {
        resultCard = column();
        resultCard.setVisibility(View.GONE);
        resultCard.setPadding(dp(15), dp(16), dp(15), dp(14));
        resultCard.setBackground(rounded(SURFACE, 19, LINE, 1));

        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout headings = column();
        TextView title = text("优化完成", 16, TEXT);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        TextView tag = text("可直接复制使用", 11, MUTED);
        tag.setPadding(0, dp(4), 0, 0);
        headings.addView(title);
        headings.addView(tag);
        titleRow.addView(headings, new LinearLayout.LayoutParams(0, -2, 1));
        copyButton = text("复制结果   ↗", 12, BG);
        copyButton.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        copyButton.setGravity(Gravity.CENTER);
        copyButton.setPadding(dp(14), dp(10), dp(14), dp(10));
        copyButton.setBackground(ripple(LIME, 12));
        copyButton.setClickable(true);
        copyButton.setFocusable(true);
        copyButton.setOnClickListener(v -> copyResult());
        titleRow.addView(copyButton);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
        titleLp.bottomMargin = dp(14);
        resultCard.addView(titleRow, titleLp);

        resultText = text("", 13, TEXT);
        resultText.setTextIsSelectable(true);
        resultText.setLineSpacing(dp(6), 1f);
        resultText.setPadding(dp(14), dp(14), dp(14), dp(14));
        resultText.setBackground(rounded(BG, 13, LINE, 1));
        resultCard.addView(resultText, new LinearLayout.LayoutParams(-1, -2));

        TextView trailing = text("" , 10, QUIET);
        trailing.setText("由「" + PromptOptimizer.getScenarios().get(selectedScenario).name + " · "
            + PromptOptimizer.getStyles().get(selectedStyle).name + "」生成");
        trailing.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams trailingLp = new LinearLayout.LayoutParams(-1, -2);
        trailingLp.topMargin = dp(10);
        resultCard.addView(trailing, trailingLp);
        resultCard.setTag(trailing);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(7);
        scrollContent.addView(resultCard, lp);
    }

    private void buildBottomBar(LinearLayout root) {
        LinearLayout bar = row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(17), dp(8), dp(17), dp(8));
        bar.setBackgroundColor(BG);
        View separator = new View(this);
        separator.setBackgroundColor(LINE);
        root.addView(separator, new LinearLayout.LayoutParams(-1, dp(1)));

        TextView examples = text("✳  示例", 11, MUTED);
        examples.setGravity(Gravity.CENTER);
        examples.setPadding(dp(6), 0, dp(6), 0);
        examples.setMinHeight(dp(44));
        examples.setBackground(ripple(SURFACE_ALT, 13));
        examples.setClickable(true);
        examples.setFocusable(true);
        examples.setOnClickListener(v -> showExamples());
        bar.addView(examples, new LinearLayout.LayoutParams(0, dp(44), 0.72f));

        optimizeButton = text("✦  优化提示词   →", 13, BG);
        optimizeButton.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        optimizeButton.setGravity(Gravity.CENTER);
        optimizeButton.setBackground(ripple(LIME, 15));
        optimizeButton.setClickable(true);
        optimizeButton.setFocusable(true);
        optimizeButton.setMinHeight(dp(49));
        optimizeButton.setOnClickListener(v -> optimize());
        LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(0, dp(49), 1.7f);
        actionLp.setMargins(dp(5), 0, dp(5), 0);
        bar.addView(optimizeButton, actionLp);

        TextView settings = text("⚙ 模型", 10, MUTED);
        settings.setGravity(Gravity.CENTER);
        settings.setPadding(dp(3), 0, dp(3), 0);
        settings.setMinHeight(dp(44));
        settings.setBackground(ripple(SURFACE_ALT, 13));
        settings.setClickable(true);
        settings.setFocusable(true);
        settings.setOnClickListener(v -> openApiSettings());
        bar.addView(settings, new LinearLayout.LayoutParams(0, dp(44), 0.88f));

        TextView records = text("☷ 历史", 10, MUTED);
        records.setGravity(Gravity.CENTER);
        records.setPadding(dp(3), 0, dp(3), 0);
        records.setMinHeight(dp(44));
        records.setBackground(ripple(SURFACE_ALT, 13));
        records.setClickable(true);
        records.setFocusable(true);
        records.setOnClickListener(v -> showHistory());
        bar.addView(records, new LinearLayout.LayoutParams(0, dp(44), 0.9f));
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(68)));
    }

    private void addSectionTitle(String number, String title, String subtitle) {
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView numberView = text(number, 10, LIME);
        numberView.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        numberView.setGravity(Gravity.CENTER);
        numberView.setBackground(rounded(SURFACE_ALT, 7, LINE, 1));
        header.addView(numberView, new LinearLayout.LayoutParams(dp(26), dp(24)));
        TextView name = text(title, 13, TEXT);
        name.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(-2, -2);
        nameLp.leftMargin = dp(9);
        header.addView(name, nameLp);
        TextView hint = text(subtitle, 10, QUIET);
        hint.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(0, -2, 1);
        header.addView(hint, hintLp);
        scrollContent.addView(header, new LinearLayout.LayoutParams(-1, dp(24)));
    }

    private TextView chip(String label, boolean selected, boolean small) {
        TextView view = text(label, small ? 11 : 12, selected ? LIME : MUTED);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(small ? 11 : 13), 0, dp(small ? 11 : 13), 0);
        view.setBackground(ripple(selected ? SURFACE_ALT : SURFACE, 22,
            selected ? LIME : LINE, 1));
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    private void refreshStyleCards() {
        for (int i = 0; i < styleOptionCards.size(); i++) {
            LinearLayout card = styleOptionCards.get(i);
            boolean selected = i == selectedStyle;
            card.setBackground(rounded(selected ? SURFACE_ALT : SURFACE, 13,
                selected ? LIME : LINE, 1));
            Object tag = card.getTag();
            if (tag instanceof TextView[]) {
                TextView[] labels = (TextView[]) tag;
                labels[0].setTextColor(selected ? LIME : MUTED);
                labels[1].setTextColor(selected ? TEXT : MUTED);
            }
            if (selected) {
                card.setScaleX(0.98f);
                card.setScaleY(0.98f);
                card.animate().scaleX(1f).scaleY(1f).setDuration(170).start();
            }
        }
    }

    private void optimize() {
        if (activeApiCall != null) {
            activeApiCall.cancel();
            optimizeButton.setEnabled(false);
            optimizeButton.setText("◌  正在取消…");
            optimizeButton.setTextColor(MUTED);
            return;
        }
        String raw = input.getText() == null ? "" : input.getText().toString();
        if (raw.trim().isEmpty()) {
            input.setError("写下你想完成的事情");
            input.requestFocus();
            Toast.makeText(this, "先写下你想完成的事情", Toast.LENGTH_SHORT).show();
            return;
        }
        hideKeyboard();
        clearResult();
        try {
            PromptOptimizer.getScenario(selectedScenario);
            PromptOptimizer.getStyle(selectedStyle);
            if (apiConfig.isOnlineEnabled()) {
                optimizeWithApi(raw);
            } else {
                OptimizedPrompt result = PromptOptimizer.optimize(raw, selectedScenario, selectedStyle);
                showResult(result);
            }
        } catch (IllegalStateException exception) {
            input.setError(exception.getMessage());
            Toast.makeText(this, exception.getMessage(), Toast.LENGTH_LONG).show();
        } catch (IllegalArgumentException exception) {
            input.setError(exception.getMessage());
        }
    }

    private void optimizeWithApi(String raw) {
        final ApiProfile profile;
        final String token;
        final PromptOptimizer.Scenario scenario = PromptOptimizer.getScenario(selectedScenario);
        final PromptOptimizer.Style style = PromptOptimizer.getStyle(selectedStyle);
        try {
            profile = apiConfig.readProfile();
            if (!profile.usesHttps()) {
                if (!profile.isHttpHostLocalOrPrivate()) {
                    throw new IllegalStateException("明文 HTTP 仅允许 localhost、.local 或私有网段地址，请改用 HTTPS 或本机/局域网服务。");
                }
                if (!apiConfig.isHttpAllowed(profile.getId())) {
                    throw new IllegalStateException("该模型配置尚未确认本地 HTTP 连接，请在 API 设置中重新确认。");
                }
            }
            token = apiConfig.readKey();
        } catch (RuntimeException exception) {
            input.setError(exception.getMessage());
            new AlertDialog.Builder(this, android.app.AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("需要重新设置 API 密钥")
                .setMessage(exception.getMessage())
                .setPositiveButton("打开 API 设置", (d, w) -> openApiSettings())
                .setNegativeButton("保持离线", (d, w) -> {
                    apiConfig.setOnlineEnabled(false);
                    refreshModeButton();
                    offlineOptimize(raw);
                })
                .show();
            return;
        }
        setOptimizing(true);
        final OpenAiCompatibleClient.Call call = new OpenAiCompatibleClient.Call();
        activeApiCall = call;
        apiExecutor.execute(() -> {
            try {
                String answer = OpenAiCompatibleClient.generate(profile, token, raw, scenario, style, call);
                OptimizedPrompt result = new OptimizedPrompt(scenario.name, style.name, answer,
                    System.currentTimeMillis(), raw);
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    activeApiCall = null;
                    setOptimizing(false);
                    if (call.isCancelled()) return;
                    showResult(result, "在线 · " + profile.getModel());
                });
            } catch (Exception exception) {
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    activeApiCall = null;
                    setOptimizing(false);
                    if (call.isCancelled()) return;
                    showApiFailure(exception.getMessage());
                });
            }
        });
    }

    private OpenAiCompatibleClient.Call activeApiCall;

    private void showResult(OptimizedPrompt optimized) {
        String source = apiConfig.isOnlineEnabled()
            ? "在线 · " + apiConfig.readProfile().getModel()
            : "离线模板";
        showResult(optimized, source);
    }

    private void showResult(OptimizedPrompt optimized, String source) {
        currentOutput = optimized.getContent();
        resultText.setText(currentOutput);
        TextView trailing = (TextView) resultCard.getTag();
        trailing.setText("由「" + optimized.getScenario() + " · " + optimized.getStyle() + "」生成 · " + source);
        history.add(optimized);
        resultCard.setVisibility(View.VISIBLE);
        resultCard.setAlpha(0f);
        resultCard.setTranslationY(dp(12));
        resultCard.setScaleX(0.985f);
        resultCard.setScaleY(0.985f);
        resultCard.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(260).start();
        if (renderScheduled) pageScroll.removeCallbacks(scrollToResult);
        renderScheduled = true;
        pageScroll.postDelayed(scrollToResult, 180);
    }

    private void showApiFailure(String reason) {
        String message = reason == null || reason.trim().isEmpty() ? "请求未完成。请检查网络和 API 配置。" : reason;
        new AlertDialog.Builder(this, android.app.AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("AI 请求未完成")
            .setMessage(message + "\n\n原始输入仍留在编辑框中，没有切换到其他服务。")
            .setPositiveButton("继续重试", (d, w) -> optimize())
            .setNeutralButton("API 设置", (d, w) -> openApiSettings())
            .setNegativeButton("切换离线", (d, w) -> {
                apiConfig.setOnlineEnabled(false);
                refreshModeButton();
                offlineOptimize(input.getText() == null ? "" : input.getText().toString());
            })
            .show();
    }

    private void setOptimizing(boolean busy) {
        optimizeButton.setEnabled(true);
        optimizeButton.setText(busy ? "×  取消本次请求" : "✦  优化提示词   →");
        optimizeButton.setTextColor(busy ? LIME : BG);
        optimizeButton.setAlpha(busy ? 0.92f : 1f);
        optimizeButton.setContentDescription(busy ? "取消本次请求" : "优化提示词");
        if (privacyNotice != null) {
            privacyNotice.setText(busy
                ? "◌   正在生成，点击按钮可随时取消"
                : (apiConfig.isOnlineEnabled()
                    ? "↗  当前模型：" + apiConfig.readProfile().getModel()
                    : "✳   离线处理，内容仅保存在此设备"));
        }
    }

    private void showModelModeOptions() {
        if (activeApiCall != null) {
            Toast.makeText(this, "AI 请求进行中，请等待当前请求结束", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!apiConfig.isConfigured()) {
            openApiSettings();
            return;
        }
        List<ApiProfile> profiles = apiConfig.listProfiles();
        String[] modes = new String[profiles.size() + 1];
        modes[0] = "●  离线模式 — 使用内置模板";
        int selected = 0;
        for (int i = 0; i < profiles.size(); i++) {
            ApiProfile profile = profiles.get(i);
            modes[i + 1] = "●  " + (profile.getName().isEmpty() ? profile.getModel() : profile.getName());
            if (apiConfig.isOnlineEnabled() && profile.getId().equals(apiConfig.getActiveProfileId())) selected = i + 1;
        }
        new AlertDialog.Builder(this, android.app.AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("选择优化方式")
            .setSingleChoiceItems(modes, selected, (dialog, which) -> {
                if (which > 0) apiConfig.selectProfile(profiles.get(which - 1).getId());
                apiConfig.setOnlineEnabled(which > 0);
                refreshModeButton();
                Toast.makeText(this, which > 0 ? "已切换到 " + profiles.get(which - 1).getName() : "已切换到离线模式", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            })
            .setNeutralButton("API 设置", (dialog, which) -> openApiSettings())
            .setNegativeButton("关闭", null)
            .show();
    }

    private void refreshModeButton() {
        if (modeButton == null || apiConfig == null) return;
        boolean online = apiConfig.isOnlineEnabled();
        if (privacyNotice != null) privacyNotice.setText(online
            ? "↗  当前模型：" + apiConfig.readProfile().getModel()
            : "✳   离线处理，内容仅保存在此设备");
        modeButton.setText(online ? "● AI 在线" : "● AI 离线");
        modeButton.setTextColor(online ? LIME : MUTED);
        modeButton.setBackground(ripple(online ? SURFACE_ALT : SURFACE, 20,
            online ? LIME : LINE, 1));
        modeButton.setScaleX(0.96f);
        modeButton.setScaleY(0.96f);
        modeButton.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
    }

    private void openApiSettings() {
        startActivity(new android.content.Intent(this, ApiSettingsActivity.class));
    }

    private void resetToOffline() {
        if (apiConfig != null) {
            apiConfig.setOnlineEnabled(false);
            refreshModeButton();
        }
    }

    private void offlineOptimize(String original) {
        if (original == null || original.trim().isEmpty()) {
            input.setError("写下你想完成的事情");
            return;
        }
        try {
            showResult(PromptOptimizer.optimize(original, selectedScenario, selectedStyle));
        } catch (IllegalArgumentException exception) {
            input.setError(exception.getMessage());
        }
    }

    private final Runnable scrollToResult = () -> {
        renderScheduled = false;
        if (resultCard != null && resultCard.getVisibility() == View.VISIBLE) {
            pageScroll.smoothScrollTo(0, Math.max(0, resultCard.getTop() - dp(18)));
        }
    };

    private void copyResult() {
        if (currentOutput.isEmpty()) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("优化后的提示词", currentOutput));
        copyButton.setText("✓   已复制");
        copyButton.setTextColor(BG);
        copyButton.postDelayed(() -> {
            if (!isFinishing() && copyButton != null) copyButton.setText("复制结果   ↗");
        }, 1500);
        Toast.makeText(this, "提示词已复制", Toast.LENGTH_SHORT).show();
    }

    private void showExamples() {
        String[] titles = {"📅  30 天英语学习计划", "⌘  编程问题，附代码示例", "✳  小红书新品推广文案", "▥  季度销售数据分析"};
        String[] prompts = {
            "为完全零基础的我制定一份 30 天英语学习计划。每天投入约 30 分钟，重点练口语和听力。\n请按周安排，每天列出具体任务、免费学习资源和检验方法。",
            "用 Python 写一个读取 CSV 文件并统计每列缺失值的脚本。\n给我完整可运行代码、依赖安装命令和使用示例，并处理编码问题。",
            "为一款主打天然成分的日常防晒霜写 3 条小红书推广文案。\n受众是注重成分的年轻上班族，语气真诚自然，避免夸大功效。",
            "帮我分析以下季度销售数据，找出增长最快和下滑最明显的产品，解释可能原因。\n按「核心结论、指标依据、建议、数据局限」整理结果。"
        };
        int[] scenarios = {2, 1, 3, 4};
        LinearLayout list = dialogColumn();
        for (int i = 0; i < titles.length; i++) {
            final int index = i;
            LinearLayout item = column();
            item.setPadding(dp(14), dp(13), dp(14), dp(13));
            item.setBackground(ripple(SURFACE, 14, LINE, 1));
            item.setClickable(true);
            item.setFocusable(true);
            TextView title = text(titles[i], 13, TEXT);
            title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            TextView desc = text(prompts[i], 11, MUTED);
            desc.setMaxLines(2);
            desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
            desc.setLineSpacing(dp(3), 1f);
            LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(-1, -2);
            descLp.topMargin = dp(6);
            item.addView(title);
            item.addView(desc, descLp);
            item.setOnClickListener(v -> {
                selectedScenario = scenarios[index];
                input.setText(prompts[index]);
                input.setSelection(input.length());
                updateScenarioViews();
                updateStyleViews();
                closeAndFocusInput();
                Toast.makeText(this, "已填入灵感示例", Toast.LENGTH_SHORT).show();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(8);
            list.addView(item, lp);
        }
        showDialog("✳  选一个灵感", "用示例打开思路，也可以直接修改。", list, null, null);
    }

    private void showHistory() {
        List<OptimizedPrompt> records = history.getAll();
        LinearLayout list = dialogColumn();
        if (records.isEmpty()) {
            LinearLayout empty = column();
            empty.setPadding(dp(8), dp(20), dp(8), dp(20));
            empty.setGravity(Gravity.CENTER);
            TextView icon = text("✳", 25, LIME);
            TextView label = text("这里会收藏你优化过的提示词", 13, MUTED);
            label.setPadding(0, dp(8), 0, 0);
            empty.addView(icon);
            empty.addView(label);
            list.addView(empty);
        } else {
            SimpleDateFormat dateFormat = new SimpleDateFormat("MM/dd  HH:mm", Locale.SIMPLIFIED_CHINESE);
            for (int i = 0; i < records.size(); i++) {
                final int index = i;
                OptimizedPrompt record = records.get(i);
                LinearLayout item = column();
                item.setPadding(dp(13), dp(12), dp(13), dp(11));
                item.setBackground(rounded(SURFACE, 13, LINE, 1));

                LinearLayout titleRow = row();
                titleRow.setGravity(Gravity.CENTER_VERTICAL);
                TextView title = text(record.getScenario() + "   ·   " + record.getStyle(), 12, LIME);
                title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
                TextView date = text(dateFormat.format(new Date(record.getCreatedAt())), 10, QUIET);
                LinearLayout.LayoutParams dateLp = new LinearLayout.LayoutParams(-2, -2);
                dateLp.rightMargin = dp(7);
                titleRow.addView(date, dateLp);
                TextView delete = text("删除", 10, QUIET);
                delete.setGravity(Gravity.CENTER);
                delete.setPadding(dp(8), dp(5), dp(8), dp(5));
                delete.setBackground(ripple(SURFACE_ALT, 7));
                delete.setClickable(true);
                delete.setFocusable(true);
                delete.setOnClickListener(v -> {
                    history.removeAt(index);
                    if (activeDialog != null) activeDialog.dismiss();
                    showHistory();
                    Toast.makeText(this, "已删除一条优化记录", Toast.LENGTH_SHORT).show();
                });
                titleRow.addView(delete);
                TextView preview = text(record.getPreview(), 11, MUTED);
                preview.setMaxLines(2);
                preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
                preview.setLineSpacing(dp(2), 1f);
                LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(-1, -2);
                previewLp.topMargin = dp(8);
                TextView useAgain = text("使用这条记录   ↗", 11, TEXT);
                useAgain.setGravity(Gravity.CENTER);
                useAgain.setPadding(dp(12), dp(8), dp(12), dp(8));
                useAgain.setBackground(ripple(SURFACE_ALT, 9));
                useAgain.setClickable(true);
                useAgain.setFocusable(true);
                LinearLayout.LayoutParams againLp = new LinearLayout.LayoutParams(-2, -2);
                againLp.topMargin = dp(9);
                item.addView(titleRow);
                item.addView(preview, previewLp);
                item.addView(useAgain, againLp);
                useAgain.setOnClickListener(v -> {
                    OptimizedPrompt selected = record;
                    selectedScenario = findScenario(selected.getScenario());
                    selectedStyle = findStyle(selected.getStyle());
                    String originalInput = selected.getOriginalInput();
                    input.setText(originalInput == null || originalInput.trim().isEmpty()
                        ? PromptOptimizer.extractOriginal(selected.getContent()) : originalInput);
                    input.setSelection(input.length());
                    currentOutput = selected.getContent();
                    resultText.setText(currentOutput);
                    ((TextView) resultCard.getTag()).setText("由「" + selected.getScenario() + " · " + selected.getStyle() + "」生成");
                    resultCard.setVisibility(View.VISIBLE);
                    updateScenarioViews();
                    updateStyleViews();
                    closeAndFocusInput();
                    Toast.makeText(this, "已恢复到输入框，也可以重新编辑", Toast.LENGTH_SHORT).show();
                });
                LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(-1, -2);
                itemLp.bottomMargin = dp(8);
                list.addView(item, itemLp);
            }
        }
        Runnable clear = records.isEmpty() ? null : () ->
            new AlertDialog.Builder(this, android.app.AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("清空优化记录")
                .setMessage("清空后，保存在这台设备上的优化记录将被删除。")
                .setNegativeButton("再想想", null)
                .setPositiveButton("清空记录", (d, which) -> {
                    history.clear();
                    if (activeDialog != null) activeDialog.dismiss();
                    showHistory();
                    Toast.makeText(this, "优化记录已清空", Toast.LENGTH_SHORT).show();
                })
                .show();
        showDialog("☷  优化记录", "最多 20 条 · 保存在此设备的应用私有存储，未加密；可逐条删除或清空", list,
            clear == null ? null : "清空", clear);
    }

    private int findScenario(String name) {
        List<PromptOptimizer.Scenario> all = PromptOptimizer.getScenarios();
        for (int i = 0; i < all.size(); i++) if (all.get(i).name.equals(name)) return i;
        return 0;
    }

    private int findStyle(String name) {
        return PromptOptimizer.styleIndexForName(name);
    }

    private void updateScenarioViews() {
        refreshScenarioChips();
    }

    private void updateStyleViews() {
        if (styleCards != null) refreshStyleCards();
    }

    private void showDialog(String title, String subtitle, View content, String positive, Runnable action) {
        LinearLayout body = column();
        body.setPadding(dp(20), dp(3), dp(20), dp(5));
        TextView subtitleView = text(subtitle, 11, MUTED);
        subtitleView.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(-1, -2);
        subtitleLp.bottomMargin = dp(13);
        body.addView(subtitleView, subtitleLp);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        body.addView(scroll, new LinearLayout.LayoutParams(-1, dp(365)));
        AlertDialog.Builder builder = new AlertDialog.Builder(this, android.app.AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle(title)
            .setView(body)
            .setNegativeButton("关闭", null);
        if (positive != null) {
            builder.setPositiveButton(positive, (ignored, which) -> { if (action != null) action.run(); });
        }
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(rounded(SURFACE, 22, LINE, 1));
                WindowManager.LayoutParams attributes = window.getAttributes();
                attributes.width = Math.min(getResources().getDisplayMetrics().widthPixels - dp(38), dp(430));
                attributes.dimAmount = 0.58f;
                window.setAttributes(attributes);
            }
            Button negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (negative != null) negative.setTextColor(MUTED);
            Button positiveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (positiveButton != null) positiveButton.setTextColor(LIME);
        });
        dialog.setOnDismissListener(d -> {
            if (activeDialog == dialog) activeDialog = null;
        });
        activeDialog = dialog;
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(rounded(SURFACE, 22, LINE, 1));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.width = Math.min(getResources().getDisplayMetrics().widthPixels - dp(38), dp(430));
            attributes.dimAmount = 0.58f;
            window.setAttributes(attributes);
        }
    }

    private LinearLayout dialogColumn() {
        LinearLayout layout = column();
        layout.setPadding(dp(1), dp(1), dp(2), dp(3));
        return layout;
    }

    private void closeAndFocusInput() {
        if (activeDialog != null) activeDialog.dismiss();
        input.postDelayed(() -> {
            input.requestFocus();
            pageScroll.smoothScrollTo(0, Math.max(0, input.getTop() - dp(16)));
            InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (manager != null) manager.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        }, 180);
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (manager != null && input != null) manager.hideSoftInputFromWindow(input.getWindowToken(), 0);
        if (input != null) input.clearFocus();
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        return layout;
    }

    private TextView text(CharSequence value, int sizeSp, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setIncludeFontPadding(true);
        return view;
    }

    private LinearLayout.LayoutParams params(int width, int height, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width < 0 ? width : dp(width),
            height < 0 ? height : dp(height));
        lp.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return lp;
    }

    private GradientDrawable rounded(int fill, int radius, int stroke, int strokeWidth) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (strokeWidth > 0) shape.setStroke(dp(strokeWidth), stroke);
        return shape;
    }

    private android.graphics.drawable.Drawable ripple(int color, int radius) {
        return ripple(color, radius, 0, 0);
    }

    private android.graphics.drawable.Drawable ripple(int color, int radius, int stroke, int strokeWidth) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(radius));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        if (strokeWidth > 0) bg.setStroke(dp(strokeWidth), stroke);
        return new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(Color.rgb(66, 81, 68)), bg, mask);
    }

    private android.graphics.drawable.Drawable rippleOverlay(int radius) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(radius));
        return new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(Color.rgb(66, 81, 68)), null, mask);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void clearResult() {
        currentOutput = "";
        if (resultText != null) resultText.setText("");
        if (resultCard != null) {
            resultCard.animate().cancel();
            resultCard.setAlpha(1f);
            resultCard.setTranslationY(0f);
            resultCard.setScaleX(1f);
            resultCard.setScaleY(1f);
            resultCard.setVisibility(View.GONE);
        }
    }

    private void restoreSavedState(Bundle state) {
        String draft = state.getString(STATE_INPUT, "");
        input.setText(draft);
        int textLength = input.length();
        int selectionStart = Math.max(0, Math.min(state.getInt(STATE_INPUT_SELECTION_START, textLength), textLength));
        int selectionEnd = Math.max(0, Math.min(state.getInt(STATE_INPUT_SELECTION_END, selectionStart), textLength));
        input.setSelection(selectionStart, selectionEnd);
        if (!currentOutput.isEmpty() && state.getBoolean(STATE_RESULT_VISIBLE, false)) {
            resultText.setText(currentOutput);
            ((TextView) resultCard.getTag()).setText(state.getString(STATE_RESULT_LABEL, "优化结果"));
            resultCard.setVisibility(View.VISIBLE);
        } else {
            clearResult();
        }
        int scrollY = Math.max(0, state.getInt(STATE_SCROLL_Y, 0));
        pageScroll.post(() -> pageScroll.scrollTo(0, scrollY));
        refreshScenarioChips();
        refreshStyleCards();
    }

    private static int validIndex(int index, int count) {
        return index >= 0 && index < count ? index : 0;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (input != null) {
            outState.putString(STATE_INPUT, input.getText() == null ? "" : input.getText().toString());
            outState.putInt(STATE_INPUT_SELECTION_START, input.getSelectionStart());
            outState.putInt(STATE_INPUT_SELECTION_END, input.getSelectionEnd());
        }
        outState.putInt(STATE_SCENARIO, selectedScenario);
        outState.putInt(STATE_STYLE, selectedStyle);
        String savedOutput = currentOutput.length() <= MAX_SAVED_OUTPUT_CHARS ? currentOutput : "";
        outState.putString(STATE_OUTPUT, savedOutput);
        outState.putBoolean(STATE_RESULT_VISIBLE, !savedOutput.isEmpty()
            && resultCard != null && resultCard.getVisibility() == View.VISIBLE);
        if (resultCard != null && resultCard.getTag() instanceof TextView) {
            outState.putString(STATE_RESULT_LABEL, ((TextView) resultCard.getTag()).getText().toString());
        }
        if (pageScroll != null) outState.putInt(STATE_SCROLL_Y, pageScroll.getScrollY());
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshModeButton();
    }

    @Override
    protected void onDestroy() {
        if (activeApiCall != null) activeApiCall.cancel();
        apiExecutor.shutdownNow();
        if (pageScroll != null && renderScheduled) pageScroll.removeCallbacks(scrollToResult);
        super.onDestroy();
    }
}
