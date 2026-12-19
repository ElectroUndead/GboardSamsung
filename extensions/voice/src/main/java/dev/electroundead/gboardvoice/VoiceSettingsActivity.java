package dev.electroundead.gboardvoice;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

public final class VoiceSettingsActivity extends Activity {
    private static final int REQ_EXPORT_JSON = 201;
    private static final int REQ_IMPORT_JSON = 202;
    private static final int REQ_IMPORT_YDIC = 203;
    private TextView dictStatusView;

    private TextView modelStatusView;
    private ProgressBar downloadProgress;
    private Button downloadBtn;
    private Button delBtn;
    private final AtomicBoolean downloadCancelled = new AtomicBoolean(false);
    private volatile boolean isDownloading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("GigaAM-Dev и облачный голос");
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshModelStatus();
        refreshDictStatus();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#121316"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, dp(32));
        scroll.addView(root);

        // Header
        TextView title = makeHeading("Голосовой ввод Gboard");
        TextView sub = makeCaption("GigaAM-Dev (transcribe.cpp, arm64) + ElevenLabs / Deepgram / Groq");
        root.addView(title);
        root.addView(sub);

        // 1. Provider card
        LinearLayout providerCard = makeCard();
        providerCard.addView(makeSectionTitle("Активный движок"));
        RadioGroup rg = new RadioGroup(this);
        String current = VoiceSettings.getProvider(this);
        String[][] providers = {
                {VoiceSettings.PROVIDER_GIGAAM_DEV, "GigaAM-Dev (офлайн, на устройстве)"},
                {VoiceSettings.PROVIDER_ELEVENLABS, "ElevenLabs Scribe v2 (облако)"},
                {VoiceSettings.PROVIDER_DEEPGRAM, "Deepgram Nova-3 (облако)"},
                {VoiceSettings.PROVIDER_GROQ, "Groq Whisper Large v3 Turbo (облако)"},
                {VoiceSettings.PROVIDER_STOCK, "Штатный голосовой ввод Gboard"}
        };
        for (int i = 0; i < providers.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setId(1000 + i);
            rb.setText(providers[i][1]);
            rb.setTextColor(Color.WHITE);
            rb.setTag(providers[i][0]);
            rb.setPadding(dp(4), dp(8), dp(4), dp(8));
            rg.addView(rb);
            if (providers[i][0].equals(current)) rb.setChecked(true);
        }
        rg.setOnCheckedChangeListener((group, checkedId) -> {
            View v = group.findViewById(checkedId);
            if (v != null && v.getTag() instanceof String) {
                VoiceSettings.setProvider(this, (String) v.getTag());
            }
        });
        providerCard.addView(rg);
        root.addView(providerCard);

        // 2. GigaAM-Dev model card
        LinearLayout modelCard = makeCard();
        modelCard.addView(makeSectionTitle("Офлайн-модель GigaAM-Dev (255 МБ)"));
        RadioGroup vrg = new RadioGroup(this);
        RadioButton rbDef = new RadioButton(this);
        rbDef.setId(2001);
        rbDef.setText("GigaAM-Dev Q8_0 (рекомендуемая)");
        rbDef.setTextColor(Color.WHITE);
        RadioButton rb10k = new RadioButton(this);
        rb10k.setId(2002);
        rb10k.setText("GigaAM-Dev 10K Q8_0 (больше IT-терминов)");
        rb10k.setTextColor(Color.WHITE);
        vrg.addView(rbDef);
        vrg.addView(rb10k);
        if (VoiceSettings.VARIANT_10K.equals(VoiceSettings.getModelVariant(this))) {
            rb10k.setChecked(true);
        } else {
            rbDef.setChecked(true);
        }
        vrg.setOnCheckedChangeListener((g, id) -> {
            VoiceSettings.setModelVariant(this, id == 2002 ? VoiceSettings.VARIANT_10K : VoiceSettings.VARIANT_DEFAULT);
            TranscribeNative.unload();
            refreshModelStatus();
        });
        modelCard.addView(vrg);

        Switch sharedSw = makeSwitch("Хранить модель в общей папке (/sdcard/GigaAM)", VoiceSettings.isUseSharedFolder(this));
        sharedSw.setOnCheckedChangeListener((b, checked) -> {
            VoiceSettings.setUseSharedFolder(this, checked);
            if (checked && !VoiceModelManager.hasAllFilesAccess()) {
                requestAllFilesAccess();
            }
            refreshModelStatus();
        });
        modelCard.addView(sharedSw);
        modelCard.addView(makeCaption("Файл не пропадёт при переустановке Gboard и доступен другим приложениям"));

        modelStatusView = makeCaption("");
        modelStatusView.setPadding(0, dp(6), 0, dp(6));
        modelCard.addView(modelStatusView);

        downloadProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        downloadProgress.setMax(100);
        downloadProgress.setVisibility(View.GONE);
        modelCard.addView(downloadProgress);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        downloadBtn = makeButton("Скачать модель", "#1A73E8");
        downloadBtn.setOnClickListener(v -> onDownloadClicked());
        delBtn = makeButton("Удалить", "#3C4043");
        delBtn.setOnClickListener(v -> {
            VoiceModelManager.deleteAllModels(this);
            refreshModelStatus();
            Toast.makeText(this, "Модели удалены", Toast.LENGTH_SHORT).show();
        });
        btnRow.addView(downloadBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        View spacer = new View(this);
        btnRow.addView(spacer, new LinearLayout.LayoutParams(dp(8), 1));
        btnRow.addView(delBtn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        modelCard.addView(btnRow);
        root.addView(modelCard);

        // 3. Cloud API keys card
        LinearLayout cloudCard = makeCard();
        cloudCard.addView(makeSectionTitle("Облачные API-ключи"));
        EditText elKey = makeSecretInput("ElevenLabs API Key", VoiceSettings.getElevenLabsKey(this));
        EditText dgKey = makeSecretInput("Deepgram API Key", VoiceSettings.getDeepgramKey(this));
        EditText gqKey = makeSecretInput("Groq API Key", VoiceSettings.getGroqKey(this));
        cloudCard.addView(makeCaption("ElevenLabs (Scribe v2):"));
        cloudCard.addView(elKey);
        cloudCard.addView(makeCaption("Deepgram (Nova-3):"));
        cloudCard.addView(dgKey);
        cloudCard.addView(makeCaption("Groq (Whisper Large v3 Turbo):"));
        cloudCard.addView(gqKey);
        Button saveKeys = makeButton("Сохранить ключи", "#1A73E8");
        saveKeys.setOnClickListener(v -> {
            VoiceSettings.setElevenLabsKey(this, elKey.getText().toString());
            VoiceSettings.setDeepgramKey(this, dgKey.getText().toString());
            VoiceSettings.setGroqKey(this, gqKey.getText().toString());
            Toast.makeText(this, "Ключи сохранены", Toast.LENGTH_SHORT).show();
        });
        cloudCard.addView(saveKeys);
        root.addView(cloudCard);

        // 4. Spacebar card
        LinearLayout spaceCard = makeCard();
        spaceCard.addView(makeSectionTitle("Управление с клавиатуры"));
        Switch swSpace = makeSwitch("Голосовой ввод по правой части пробела", VoiceSettings.isSpacebarVoiceEnabled(this));
        swSpace.setOnCheckedChangeListener((b, c) -> VoiceSettings.setSpacebarVoiceEnabled(this, c));
        Switch swHold = makeSwitch("Запись по удержанию пробела", VoiceSettings.isSpacebarHoldMode(this));
        swHold.setOnCheckedChangeListener((b, c) -> VoiceSettings.setSpacebarHoldMode(this, c));
        Switch swMic = makeSwitch("Скрыть микрофон в шапке клавиатуры", VoiceSettings.isHideHeaderMic(this));
        swMic.setOnCheckedChangeListener((b, c) -> VoiceSettings.setHideHeaderMic(this, c));
        spaceCard.addView(swSpace);
        spaceCard.addView(swHold);
        spaceCard.addView(makeCaption("Зажмите правую часть пробела, пока говорите. Если выключено — нажатие включает и останавливает запись."));
        spaceCard.addView(swMic);
        root.addView(spaceCard);

        // 4b. External offline dictionary (YDIC) card
        LinearLayout dictCard = makeCard();
        dictCard.addView(makeSectionTitle("Внешний офлайн-словарь (YDIC)"));
        Switch swDict = makeSwitch(
                "Показывать подсказки из внешнего словаря",
                dev.electroundead.gboardvoice.yandexdict.GboardYandexDictSettings.isEnabled(this));
        swDict.setOnCheckedChangeListener((b, c) -> {
            dev.electroundead.gboardvoice.yandexdict.GboardYandexDictSettings.setEnabled(this, c);
            refreshDictStatus();
        });
        dictCard.addView(swDict);
        dictCard.addView(makeCaption("Подсказки префиксов и следующего слова (биграммы/триграммы) из файла .ydic поверх полосы кандидатов Gboard."));
        dictStatusView = makeCaption("");
        dictStatusView.setPadding(0, dp(6), 0, dp(8));
        dictCard.addView(dictStatusView);
        LinearLayout dRow = new LinearLayout(this);
        dRow.setOrientation(LinearLayout.HORIZONTAL);
        Button pickDictBtn = makeButton("Выбрать .ydic файл", "#1A73E8");
        pickDictBtn.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT_YDIC);
        });
        Button delDictBtn = makeButton("Удалить", "#5F6368");
        delDictBtn.setOnClickListener(v -> {
            File priv = dev.electroundead.gboardvoice.yandexdict.GboardYandexDictSettings.getPrivateDictFile(this);
            if (priv.exists()) priv.delete();
            dev.electroundead.gboardvoice.yandexdict.GboardYandexDictSettings.setCustomFilePath(this, null);
            refreshDictStatus();
            Toast.makeText(this, "Локальная копия словаря удалена", Toast.LENGTH_SHORT).show();
        });
        dRow.addView(pickDictBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        dRow.addView(new View(this), new LinearLayout.LayoutParams(dp(8), 1));
        dRow.addView(delDictBtn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        dictCard.addView(dRow);
        root.addView(dictCard);

        // 4c. Per-app keyboard language card
        LinearLayout appLangCard = makeCard();
        appLangCard.addView(makeSectionTitle("Язык клавиатуры по приложениям"));
        appLangCard.addView(makeCaption("Автоматически переключает раскладку Gboard при открытии выбранного приложения (например, русский в мессенджерах, английский в терминале)."));
        Button openAppLangBtn = makeButton("Настроить языки приложений", "#1A73E8");
        openAppLangBtn.setOnClickListener(v -> {
            try {
                Intent i = new Intent();
                i.setClassName(getPackageName(), "dev.electroundead.gboardvoice.applanguage.AppLanguageActivity");
                startActivity(i);
            } catch (Throwable t) {
                Toast.makeText(this, "Патч «Per-app keyboard language» не применён", Toast.LENGTH_SHORT).show();
            }
        });
        appLangCard.addView(openAppLangBtn);
        root.addView(appLangCard);

        // 5. Backup card
        LinearLayout backupCard = makeCard();
        backupCard.addView(makeSectionTitle("Резервная копия (JSON)"));
        LinearLayout bRow = new LinearLayout(this);
        bRow.setOrientation(LinearLayout.HORIZONTAL);
        Button expBtn = makeButton("Экспорт JSON", "#3C4043");
        expBtn.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "gboard-voice-backup.json");
            startActivityForResult(i, REQ_EXPORT_JSON);
        });
        Button impBtn = makeButton("Импорт JSON", "#3C4043");
        impBtn.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT_JSON);
        });
        bRow.addView(expBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        bRow.addView(new View(this), new LinearLayout.LayoutParams(dp(8), 1));
        bRow.addView(impBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        backupCard.addView(bRow);
        root.addView(backupCard);

        setContentView(scroll);
        refreshModelStatus();
        refreshDictStatus();
    }

    private void onDownloadClicked() {
        if (isDownloading) {
            downloadCancelled.set(true);
            return;
        }
        if (VoiceModelManager.resolveActiveModelFile(this) != null) {
            refreshModelStatus();
            return;
        }
        isDownloading = true;
        downloadCancelled.set(false);
        downloadBtn.setEnabled(true);
        downloadBtn.setAlpha(1.0f);
        downloadBtn.setText("Отменить");
        if (delBtn != null) {
            delBtn.setEnabled(false);
            delBtn.setAlpha(0.45f);
        }
        downloadProgress.setVisibility(View.VISIBLE);
        downloadProgress.setIndeterminate(true);
        String variant = VoiceSettings.getModelVariant(this);
        new Thread(() -> {
            try {
                File f = VoiceModelManager.downloadModel(this, variant, downloadCancelled, (done, total) ->
                        runOnUiThread(() -> {
                            if (total > 0) {
                                downloadProgress.setIndeterminate(false);
                                downloadProgress.setProgress((int) ((done * 100L) / total));
                                modelStatusView.setText(String.format("Загрузка: %.1f / %.1f МБ",
                                        done / (1024f * 1024f), total / (1024f * 1024f)));
                            }
                        }));
                runOnUiThread(() -> Toast.makeText(this, "Готово: " + f.getName(), Toast.LENGTH_SHORT).show());
            } catch (Throwable t) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + t.getMessage(), Toast.LENGTH_LONG).show());
            } finally {
                isDownloading = false;
                runOnUiThread(() -> {
                    downloadBtn.setText("Скачать модель");
                    downloadProgress.setVisibility(View.GONE);
                    refreshModelStatus();
                });
            }
        }, "gboard-voice-dl").start();
    }

    private void refreshModelStatus() {
        if (modelStatusView == null) return;
        if (isDownloading) {
            if (downloadBtn != null) {
                downloadBtn.setEnabled(true);
                downloadBtn.setAlpha(1.0f);
                downloadBtn.setText("Отменить");
            }
            if (delBtn != null) {
                delBtn.setEnabled(false);
                delBtn.setAlpha(0.45f);
            }
            return;
        }
        File active = VoiceModelManager.resolveActiveModelFile(this);
        if (active != null) {
            float mb = active.length() / (1024f * 1024f);
            modelStatusView.setText(String.format("Установлена: %s (%.0f МБ)\n%s",
                    active.getName(), mb, active.getParent()));
            modelStatusView.setTextColor(Color.parseColor("#81C995"));
            if (downloadBtn != null) {
                downloadBtn.setEnabled(false);
                downloadBtn.setAlpha(0.55f);
                downloadBtn.setText("Модель скачана");
            }
            if (delBtn != null) {
                delBtn.setEnabled(true);
                delBtn.setAlpha(1.0f);
            }
        } else {
            String dir = VoiceModelManager.resolveTargetDir(this).getAbsolutePath();
            modelStatusView.setText("Не скачана. Папка назначения: " + dir);
            modelStatusView.setTextColor(Color.parseColor("#F28B82"));
            if (downloadBtn != null) {
                downloadBtn.setEnabled(true);
                downloadBtn.setAlpha(1.0f);
                downloadBtn.setText("Скачать модель");
            }
            if (delBtn != null) {
                delBtn.setEnabled(false);
                delBtn.setAlpha(0.45f);
            }
        }
    }

    private void requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Throwable t) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            if (requestCode == REQ_EXPORT_JSON) {
                String json = VoiceSettingsBackup.exportJson(this);
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    os.write(json.getBytes(StandardCharsets.UTF_8));
                }
                Toast.makeText(this, "Настройки экспортированы", Toast.LENGTH_SHORT).show();
            } else if (requestCode == REQ_IMPORT_JSON) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    byte[] buf = new byte[4096];
                    int r;
                    while ((r = is.read(buf)) > 0) bos.write(buf, 0, r);
                }
                VoiceSettingsBackup.importJson(this, new String(bos.toByteArray(), StandardCharsets.UTF_8));
                Toast.makeText(this, "Настройки импортированы", Toast.LENGTH_SHORT).show();
                recreate();
            } else if (requestCode == REQ_IMPORT_YDIC) {
                File target = dev.electroundead.gboardvoice.yandexdict.GboardYandexDictSettings.getPrivateDictFile(this);
                File parent = target.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                try (InputStream is = getContentResolver().openInputStream(uri);
                     java.io.FileOutputStream fos = new java.io.FileOutputStream(target)) {
                    byte[] buf = new byte[32768];
                    int r;
                    while ((r = is.read(buf)) > 0) fos.write(buf, 0, r);
                }
                dev.electroundead.gboardvoice.yandexdict.GboardYandexDictSettings.setCustomFilePath(this, target.getAbsolutePath());
                refreshDictStatus();
                Toast.makeText(this, "Словарь загружен (" + (target.length() / (1024 * 1024)) + " МБ)", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable t) {
            Toast.makeText(this, "Ошибка: " + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void refreshDictStatus() {
        if (dictStatusView == null) return;
        File active = dev.electroundead.gboardvoice.yandexdict.GboardYandexDictSettings.resolveActiveDictFile(this);
        if (active != null && active.isFile()) {
            dictStatusView.setText(String.format("Файл: %s (%.1f МБ)",
                    active.getName(), active.length() / (1024f * 1024f)));
            dictStatusView.setTextColor(Color.parseColor("#81C995"));
        } else {
            dictStatusView.setText("Файл .ydic не найден (выберите файл или положите yandex_max_ru.ydic в /sdcard/Download/)");
            dictStatusView.setTextColor(Color.parseColor("#F28B82"));
        }
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1E2025"));
        bg.setCornerRadius(dp(14));
        card.setBackground(bg);
        int p = dp(14);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView makeHeading(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private TextView makeSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#8AB4F8"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, 0, 0, dp(8));
        return tv;
    }

    private TextView makeCaption(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#9AA0A6"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        return tv;
    }

    private Switch makeSwitch(String text, boolean checked) {
        Switch sw = new Switch(this);
        sw.setText(text);
        sw.setTextColor(Color.WHITE);
        sw.setChecked(checked);
        sw.setPadding(0, dp(8), 0, dp(8));
        return sw;
    }

    private EditText makeSecretInput(String hint, String value) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(Color.parseColor("#6E737D"));
        et.setTextColor(Color.WHITE);
        et.setText(value);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return et;
    }

    private Button makeButton(String text, String hexColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(hexColor));
        bg.setCornerRadius(dp(10));
        b.setBackground(bg);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        return b;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}