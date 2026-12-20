package com.sent.promptoptimizer;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Device smoke checks use their own preferences and fixture-only credentials. No external AI is called. */
public final class FeatureSmokeInstrumentation extends Instrumentation {
    private final List<String> checks = new ArrayList<>();
    private ApiSettingsActivity settings;
    private ApiConfigStore config;

    private static final class TestContext extends ContextWrapper {
        private final String suffix;
        TestContext(Context base, String suffix) { super(base); this.suffix = suffix; }
        @Override public Context getApplicationContext() { return this; }
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            return super.getSharedPreferences(name + suffix, mode);
        }
    }

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            smokeMigration();
            smokeUiAndProtocols();
            smokeMainRotationAndLandscape();
            result.putString("stream", "\nPASS: " + checks.size() + " device checks\n" + String.join("\n", checks) + "\n");
            result.putInt("passed", checks.size());
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            try { screenshot("v2.2-device-failure.png"); } catch (Throwable ignored) { }
            result.putString("stream", "\nFAIL: " + failure + "\n" + android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void smokeMigration() throws Exception {
        TestContext context = new TestContext(getTargetContext(), ".migration_v220");
        SharedPreferences options = context.getSharedPreferences("model_api_configuration", Context.MODE_PRIVATE);
        SharedPreferences tokens = context.getSharedPreferences("encrypted_model_credentials", Context.MODE_PRIVATE);
        options.edit().clear().commit();
        tokens.edit().clear().commit();
        String base = "http://127.0.0.1:18765/v1";
        new ApiKeyStore(context).save("fixture-seed", "migration-fixture-only", base);
        String ciphertext = tokens.getString("encrypted_token_v1_fixture-seed", "");
        tokens.edit().clear().putString("encrypted_token_v1", ciphertext).putString("bound_endpoint", base).commit();
        options.edit().putBoolean("configured", true).putBoolean("online", true).putBoolean("allow_http", true)
            .putString("provider", ApiProfile.PROVIDER_CUSTOM).putString("base_url", base)
            .putString("model", "mock-native-2.0").putString("protocol", ApiProfile.PROTOCOL_RESPONSES)
            .putFloat("temperature", 0.4f).putInt("max_tokens", 4096).commit();
        ApiConfigStore migrated = new ApiConfigStore(context);
        require(migrated.listProfiles().size() == 1, "Legacy profile migrates once");
        require(migrated.readProfile().getMaxInputTokens() == 128000
            && migrated.readProfile().usesResponsesProtocol() && migrated.readProfile().getMaxTokens() == 4096,
            "Legacy model options and new defaults survive migration");
        require("migration-fixture-only".equals(migrated.readKey()), "Old AES-GCM ciphertext is readable after migration");
        require(!tokens.contains("encrypted_token_v1") && migrated.isOnlineEnabled() && migrated.isHttpAllowed(),
            "Legacy key is reindexed and online/HTTP choices survive");
        ApiConfigStore reopened = new ApiConfigStore(context);
        require(reopened.listProfiles().size() == 1 && "migration-fixture-only".equals(reopened.readKey()),
            "Reopening does not remove or duplicate migrated credentials");
    }

    private void smokeUiAndProtocols() throws Exception {
        TestContext context = new TestContext(getTargetContext(), ".feature_v220");
        context.getSharedPreferences("model_api_configuration", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("encrypted_model_credentials", Context.MODE_PRIVATE).edit().clear().commit();
        config = new ApiConfigStore(context);
        settings = (ApiSettingsActivity) startActivitySync(new Intent(getTargetContext(), ApiSettingsActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        main(() -> {
            setField(settings, "config", config);
            settings.setContentView((View) invoke(settings, "createScreen"));
        });
        waitForIdleSync();
        final int[] protocolCount = new int[1];
        main(() -> protocolCount[0] = ((Spinner) getField(settings, "protocolField")).getAdapter().getCount());
        require(protocolCount[0] == 4, "All four native protocols are selectable in settings");
        main(() -> ((TextView) getField(settings, "newProfileButton")).performClick());
        waitForIdleSync();
        require(config.listProfiles().isEmpty(), "New configuration is a draft until the save action");
        String[] protocols = {ApiProfile.PROTOCOL_CHAT_COMPLETIONS, ApiProfile.PROTOCOL_RESPONSES,
            ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES, ApiProfile.PROTOCOL_GEMINI};
        String[] models = {"mock-native-2.0", "mock-native-responses", "mock-claude", "models/mock-gemini"};
        String[] names = {"Chat 主力", "Responses 写作", "Claude 测试", "Gemini 测试"};
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < protocols.length; i++) {
            final int index = i;
            ApiProfile draft = new ApiProfile("", names[i], ApiProfile.PROVIDER_CUSTOM,
                i == 3 ? "http://127.0.0.1:18765/v1beta" : "http://127.0.0.1:18765/v1",
                models[i], 0.5f, 64000 + i * 1024, 4096, ApiProfile.THINKING_AUTO, protocols[i]);
            main(() -> {
                invokeProfile(settings, draft);
                ((EditText) getField(settings, "keyField")).setText("fixture-key-" + index);
                ((CheckBox) getField(settings, "allowHttp")).setChecked(true);
            });
            waitForIdleSync();
            main(() -> invoke(settings, "saveAndEnable"));
            waitForIdleSync();
            require(!settings.isFinishing() && config.listProfiles().size() == i + 1,
                names[i] + ": saving keeps settings open and adds one visible profile");
            ApiProfile saved = new ApiConfigStore(context).readProfile();
            ids.add(saved.getId());
            require(saved.getId().equals(draft.getId()) && saved.getMaxInputTokens() == draft.getMaxInputTokens()
                && saved.getMaxTokens() == 4096 && saved.getProtocol().equals(protocols[i]),
                names[i] + ": selected profile and generation options reload from disk");
            require(("fixture-key-" + i).equals(config.readKey(saved.getId())), names[i] + ": independent encrypted key reloads");
            require(OpenAiCompatibleClient.fetchModels(saved, config.readKey(), new OpenAiCompatibleClient.Call()).contains(models[i]),
                names[i] + ": authenticated model catalogue over emulator HTTP");
            String answer = OpenAiCompatibleClient.generate(saved, config.readKey(), "设备端四协议测试 ✨",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
            require(answer.contains("Mock AI 2.3.2") && answer.contains("设备端四协议测试 ✨"),
                names[i] + ": UTF-8 SSE generation over emulator HTTP");
        }
        main(() -> invoke(settings, "testApi"));
        require(waitForText("连接成功", 15000), "Connection test button reaches success dialog using saved Gemini key");
        clickExactText("稍后保存");
        waitForIdleSync();
        screenshot("v2.3-saved-profiles.png");
        main(() -> ((ScrollView) getField(settings, "pageScroll")).fullScroll(View.FOCUS_DOWN));
        waitForIdleSync();
        screenshot("v2.3-generation-settings.png");
        ApiProfile first = config.readProfile(ids.get(0));
        ApiProfile edited = new ApiProfile(first.getId(), "Chat 已编辑", first.getProvider(), first.getBaseUrl(), first.getModel(),
            0.2f, 32000, 8192, ApiProfile.THINKING_HIGH, first.getProtocol());
        main(() -> { invokeProfile(settings, edited); invoke(settings, "saveAndEnable"); });
        require(config.listProfiles().size() == 4 && config.readProfile().getMaxTokens() == 8192
            && ApiProfile.THINKING_HIGH.equals(config.readProfile().getThinkingStrength()),
            "Editing updates the same ID and persists output/thinking values without adding duplicates");
        require("fixture-key-0".equals(config.readKey(ids.get(0))) && "fixture-key-1".equals(config.readKey(ids.get(1))),
            "Blank key during edits preserves this profile key and other profile keys");
        String serializedTokens = context.getSharedPreferences("encrypted_model_credentials", Context.MODE_PRIVATE).getAll().toString();
        require(!serializedTokens.contains("fixture-key-"), "Credential preferences contain ciphertext only");
        config.selectProfile(ids.get(1));
        require("fixture-key-1".equals(new ApiConfigStore(context).readKey()), "Switching profiles reloads the matching API key");
        ApiProfile moved = new ApiProfile(first.getId(), edited.getName(), first.getProvider(), "https://different.invalid/v1",
            first.getModel(), 0.2f, 32000, 8192, ApiProfile.THINKING_AUTO, first.getProtocol());
        config.save(moved, "", false, false);
        require(!config.hasSavedKey(first.getId()) && "fixture-key-1".equals(config.readKey(ids.get(1))),
            "Changing an endpoint clears only that profile key");
        require(!config.isHttpAllowed(first.getId()) && config.isHttpAllowed(ids.get(1)),
            "HTTP consent belongs to each saved profile");
        config.selectProfile(ids.get(3));
        main(() -> { invokeProfile(settings, config.readProfile()); invoke(settings, "deleteCurrentProfile"); });
        require(waitForText("删除模型配置", 5000), "Delete action asks confirmation in the device UI");
        clickExactText("删除");
        waitForIdleSync();
        require(config.listProfiles().size() == 3 && !config.hasSavedKey(ids.get(3))
            && "fixture-key-1".equals(config.readKey(ids.get(1))), "Deleting a profile removes its key and preserves other profiles");
        main(() -> {
            invokeProfile(settings, config.readProfile(ids.get(1)));
            invoke(settings, "browseProfiles");
        });
        require(waitForText("模型配置库", 5000), "Saved profile browser opens after edits and deletion");
        screenshot("v2.2-profile-browser.png");
        final android.widget.ListView[] browserList = new android.widget.ListView[1];
        main(() -> {
            android.app.AlertDialog browser = (android.app.AlertDialog) getField(settings, "profileBrowserDialog");
            View decor = browser.getWindow().getDecorView();
            EditText search = (EditText) findWidget(decor, EditText.class);
            browserList[0] = (android.widget.ListView) findWidget(decor, android.widget.ListView.class);
            search.setText("ponses");
        });
        long deadline = System.currentTimeMillis() + 5000;
        final int[] found = new int[1];
        do {
            main(() -> found[0] = browserList[0].getAdapter().getCount());
            if (found[0] == 1) break;
            Thread.sleep(100);
        } while (System.currentTimeMillis() < deadline);
        require(found[0] == 1, "Profile browser finds a model by a substring of its name");
        main(() -> browserList[0].performItemClick(browserList[0].getChildAt(0), 0, 0));
        waitForIdleSync();
        require(config.getActiveProfileId().equals(ids.get(1)), "Selecting a search result loads the original saved profile");
        main(() -> settings.finish());
        MainActivity home = (MainActivity) startActivitySync(new Intent(getTargetContext(), MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        main(() -> { setField(home, "apiConfig", config); invoke(home, "showModelModeOptions"); });
        require(waitForText("Responses 写作", 5000), "Home model chooser lists saved model names");
        clickExactText("●  Responses 写作");
        waitForIdleSync();
        require(config.isOnlineEnabled() && config.getActiveProfileId().equals(ids.get(1)), "Home model chooser switches to the selected saved configuration");
        main(() -> home.finish());
    }

    private void smokeMainRotationAndLandscape() throws Exception {
        MainActivity current = (MainActivity) startActivitySync(new Intent(getTargetContext(), MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        final MainActivity initialActivity = current;
        @SuppressWarnings("unchecked")
        List<LinearLayout> styleCards = (List<LinearLayout>) getField(initialActivity, "styleOptionCards");
        String[] expectedStyles = {"清晰具体", "结构严谨", "分析决策"};
        require(styleCards.size() == expectedStyles.length, "Home renders all three optimization directions");
        main(() -> {
            EditText draftInput = (EditText) getField(initialActivity, "input");
            TextView clearInput = (TextView) getField(initialActivity, "clearInputButton");
            draftInput.setText("快速清空测试");
            require(clearInput.getVisibility() == View.VISIBLE, "Clear action appears when the input has content");
            require(clearInput.performClick() && draftInput.length() == 0,
                "Clear action removes the draft without leaving the editor");
            require(clearInput.getVisibility() == View.INVISIBLE, "Clear action hides after the input is empty");
        });
        waitForIdleSync();
        for (int i = 0; i < expectedStyles.length; i++) {
            final int index = i;
            final LinearLayout card = styleCards.get(i);
            main(() -> {
                require(card.getContentDescription().toString().contains(expectedStyles[index]),
                    expectedStyles[index] + ": card explains its direction");
                require(card.performClick(), expectedStyles[index] + ": direction card is selectable");
                require((int) getField(initialActivity, "selectedStyle") == index,
                    expectedStyles[index] + ": selection updates to the chosen direction");
            });
        }
        int originalOrientation = current.getResources().getConfiguration().orientation;
        int returnOrientation = originalOrientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        try {
            main(() -> {
                EditText input = (EditText) getField(initialActivity, "input");
                input.setText("ROTATION-DRAFT-ALPHA 😀");
                input.setSelection(input.length());
                setField(initialActivity, "selectedScenario", 4);
                setField(initialActivity, "selectedStyle", 2);
                invoke(initialActivity, "updateScenarioViews");
                invoke(initialActivity, "updateStyleViews");
                setField(initialActivity, "currentOutput", "ROTATION-RESULT-OMEGA");
                ((TextView) getField(initialActivity, "resultText")).setText("ROTATION-RESULT-OMEGA");
                android.widget.LinearLayout result = (android.widget.LinearLayout) getField(initialActivity, "resultCard");
                ((TextView) result.getTag()).setText("由「数据分析 · 分析决策」生成 · 测试");
                result.setVisibility(View.VISIBLE);
            });
            waitForIdleSync();

            int requestedLandscape = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
            ActivityMonitor landscapeMonitor = addMonitor(MainActivity.class.getName(), null, false);
            MainActivity beforeLandscape = current;
            main(() -> beforeLandscape.setRequestedOrientation(requestedLandscape));
            current = (MainActivity) landscapeMonitor.waitForActivityWithTimeout(10000);
            removeMonitor(landscapeMonitor);
            require(current != null, "Landscape transition recreates the main activity");
            waitForIdleSync();
            Thread.sleep(250);
            assertRestoredMainState(current, true);

            ActivityMonitor portraitMonitor = addMonitor(MainActivity.class.getName(), null, false);
            MainActivity beforePortrait = current;
            main(() -> beforePortrait.setRequestedOrientation(returnOrientation));
            current = (MainActivity) portraitMonitor.waitForActivityWithTimeout(10000);
            removeMonitor(portraitMonitor);
            require(current != null, "Returning to portrait recreates the main activity");
            waitForIdleSync();
            assertRestoredMainState(current, false);
        } finally {
            MainActivity ending = current != null ? current : initialActivity;
            if (!ending.isFinishing()) {
                main(() -> {
                    ending.setRequestedOrientation(returnOrientation);
                    ending.finish();
                });
            }
            waitForIdleSync();
        }
    }

    private void assertRestoredMainState(MainActivity activity, boolean landscape) throws Exception {
        final String[] inputValue = new String[1];
        final String[] counterValue = new String[1];
        final String[] outputValue = new String[1];
        final int[] scenario = new int[1];
        final int[] style = new int[1];
        final int[] editorHeight = new int[1];
        final int[] resultVisibility = new int[1];
        main(() -> {
            EditText input = (EditText) getField(activity, "input");
            inputValue[0] = input.getText().toString();
            counterValue[0] = ((TextView) getField(activity, "counter")).getText().toString();
            outputValue[0] = ((TextView) getField(activity, "resultText")).getText().toString();
            scenario[0] = (int) getField(activity, "selectedScenario");
            style[0] = (int) getField(activity, "selectedStyle");
            editorHeight[0] = input.getHeight();
            resultVisibility[0] = ((View) getField(activity, "resultCard")).getVisibility();
        });
        require("ROTATION-DRAFT-ALPHA 😀".equals(inputValue[0]), "Input draft and emoji survive activity recreation");
        require(counterValue[0].startsWith(PromptText.codePointCount("ROTATION-DRAFT-ALPHA 😀")
            + " / " + PromptOptimizer.MAX_INPUT_LENGTH),
            "Input counter uses Unicode code-point units after restoration");
        require(scenario[0] == 4 && style[0] == 2, "Selected scenario and style survive activity recreation");
        require("ROTATION-RESULT-OMEGA".equals(outputValue[0]) && resultVisibility[0] == View.VISIBLE,
            "Current result card survives activity recreation");
        if (landscape) {
            float density = activity.getResources().getDisplayMetrics().density;
            require(editorHeight[0] >= (int) (100 * density), "Landscape editor keeps a usable minimum height");
        }
    }

    private static View findWidget(View view, Class<?> type) {
        if (type.isInstance(view)) return view;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findWidget(group.getChildAt(i), type);
                if (found != null) return found;
            }
        }
        return null;
    }

    private interface Work { void run() throws Exception; }
    private void main(Work work) throws Exception {
        final Throwable[] failure = new Throwable[1];
        runOnMainSync(() -> { try { work.run(); } catch (Throwable problem) { failure[0] = problem; } });
        if (failure[0] != null) throw new Exception(failure[0]);
    }
    private static Object getField(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(object);
    }
    private static void setField(Object object, String name, Object value) throws Exception {
        Field field = object.getClass().getDeclaredField(name); field.setAccessible(true); field.set(object, value);
    }
    private static Object invoke(Object object, String name) throws Exception {
        Method method = object.getClass().getDeclaredMethod(name); method.setAccessible(true); return method.invoke(object);
    }
    private static void invokeProfile(Object object, ApiProfile profile) throws Exception {
        Method method = object.getClass().getDeclaredMethod("loadProfileIntoForm", ApiProfile.class);
        method.setAccessible(true); method.invoke(object, profile);
    }
    private void require(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
        checks.add("PASS " + label);
    }
    private boolean waitForText(String text, long timeout) throws Exception {
        long deadline = System.currentTimeMillis() + timeout;
        do {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            if (root != null && !root.findAccessibilityNodeInfosByText(text).isEmpty()) return true;
            Thread.sleep(150);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }
    private void clickExactText(String label) throws Exception {
        AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
        if (root != null) for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(label)) {
            if (label.contentEquals(node.getText() == null ? "" : node.getText())
                && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
        }
        throw new AssertionError("Button not found: " + label);
    }
    private void screenshot(String name) throws Exception {
        Bitmap screenshot = getUiAutomation().takeScreenshot();
        if (screenshot == null) {
            android.util.Log.i("FeatureSmokeInstrumentation", "Optional screenshot skipped: " + name);
            return;
        }
        File output = new File(getTargetContext().getExternalFilesDir(null), name);
        try (FileOutputStream stream = new FileOutputStream(output)) {
            screenshot.compress(Bitmap.CompressFormat.PNG, 100, stream);
        } finally {
            screenshot.recycle();
        }
    }
}
