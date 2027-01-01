package com.tinyasr.app;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {
    private static final int REQ_RECORD_AUDIO = 1001;
    private static final int REQ_PICK_AUDIO = 1002;
    private static final int SAMPLE_RATE = 16000;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean isRecording = new AtomicBoolean(false);
    private final AtomicBoolean isBusy = new AtomicBoolean(false);

    private ModelManager modelManager;
    private String currentLang = "vi";
    private long modelHandle = 0;

    private TextView tvStatus;
    private TextView tvTranscript;
    private ScrollView scrollView;
    private ProgressBar progressBar;
    private Button btnLangVi;
    private Button btnLangEn;
    private Button btnFile;
    private Button btnMic;
    private Button btnCopy;
    private Button btnClear;

    private final StringBuilder committedText = new StringBuilder();
    private String partialText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        modelManager = new ModelManager(this);
        buildUi();
        loadOrDownloadModel();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable roundRect(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) {
            d.setStroke(dp(strokeDp), strokeColor);
        }
        return d;
    }

    private GradientDrawable circle(int color, int strokeColor, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        if (strokeDp > 0) {
            d.setStroke(dp(strokeDp), strokeColor);
        }
        return d;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B0F19"));
        root.setPadding(dp(16), dp(14), dp(16), dp(18));

        // Top Bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(this);
        int ver = 0;
        try {
            ver = TinyAsrNative.nativeVersion();
        } catch (Throwable ignored) {
        }
        tvTitle.setText("TinyASR" + (ver > 0 ? " v" + ver : ""));
        tvTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(tvTitle, titleLp);

        btnLangVi = makePillButton("VI", true);
        btnLangVi.setOnClickListener(v -> switchLanguage("vi"));
        LinearLayout.LayoutParams langLp = new LinearLayout.LayoutParams(dp(46), dp(34));
        langLp.rightMargin = dp(6);
        header.addView(btnLangVi, langLp);

        btnLangEn = makePillButton("EN", false);
        btnLangEn.setOnClickListener(v -> switchLanguage("en"));
        LinearLayout.LayoutParams langEnLp = new LinearLayout.LayoutParams(dp(46), dp(34));
        langEnLp.rightMargin = dp(8);
        header.addView(btnLangEn, langEnLp);

        btnFile = makePillButton("File", false);
        btnFile.setOnClickListener(v -> pickAudioFile());
        LinearLayout.LayoutParams fileLp = new LinearLayout.LayoutParams(dp(56), dp(34));
        header.addView(btnFile, fileLp);

        root.addView(header);

        // Status row
        tvStatus = new TextView(this);
        tvStatus.setText("Đang khởi tạo...");
        tvStatus.setTextColor(Color.parseColor("#94A3B8"));
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(10);
        root.addView(tvStatus, statusLp);

        // Progress bar
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        pbLp.topMargin = dp(6);
        root.addView(progressBar, pbLp);

        // Transcript card
        scrollView = new ScrollView(this);
        scrollView.setBackground(roundRect(Color.parseColor("#111827"), 16, Color.parseColor("#1F2937"), 1));
        scrollView.setPadding(dp(16), dp(14), dp(16), dp(14));
        scrollView.setFillViewport(true);

        tvTranscript = new TextView(this);
        tvTranscript.setTextColor(Color.parseColor("#F1F5F9"));
        tvTranscript.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tvTranscript.setLineSpacing(dp(4), 1.0f);
        tvTranscript.setTextIsSelectable(true);
        tvTranscript.setHint("Nhấn nút Micro bên dưới để nói, hoặc chọn File âm thanh để gỡ băng offline...");
        tvTranscript.setHintTextColor(Color.parseColor("#475569"));
        scrollView.addView(tvTranscript, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        svLp.topMargin = dp(12);
        svLp.bottomMargin = dp(18);
        root.addView(scrollView, svLp);

        // Bottom controls (independent round buttons)
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);

        btnCopy = makeCircleButton("Copy", 56, Color.parseColor("#1E293B"), Color.parseColor("#334155"), Color.parseColor("#E2E8F0"), 13);
        btnCopy.setOnClickListener(v -> copyTranscript());
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(dp(56), dp(56));
        copyLp.rightMargin = dp(28);
        controls.addView(btnCopy, copyLp);

        btnMic = makeCircleButton("NÓI", 76, Color.parseColor("#F59E0B"), Color.parseColor("#FCD34D"), Color.parseColor("#0B0F19"), 16);
        btnMic.setTypeface(Typeface.DEFAULT_BOLD);
        btnMic.setOnClickListener(v -> toggleRecording());
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(dp(76), dp(76));
        controls.addView(btnMic, micLp);

        btnClear = makeCircleButton("Xoá", 56, Color.parseColor("#1E293B"), Color.parseColor("#334155"), Color.parseColor("#F87171"), 13);
        btnClear.setOnClickListener(v -> clearTranscript());
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(dp(56), dp(56));
        clearLp.leftMargin = dp(28);
        controls.addView(btnClear, clearLp);

        root.addView(controls);
        setContentView(root);
    }

    private Button makePillButton(String text, boolean active) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setPadding(0, 0, 0, 0);
        stylePillButton(b, active);
        return b;
    }

    private void stylePillButton(Button b, boolean active) {
        if (active) {
            b.setBackground(roundRect(Color.parseColor("#F59E0B"), 17, 0, 0));
            b.setTextColor(Color.parseColor("#0B0F19"));
            b.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            b.setBackground(roundRect(Color.parseColor("#1E293B"), 17, Color.parseColor("#334155"), 1));
            b.setTextColor(Color.parseColor("#CBD5E1"));
            b.setTypeface(Typeface.DEFAULT);
        }
    }

    private Button makeCircleButton(String text, int sizeDp, int bg, int stroke, int textColor, int sp) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(textColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(circle(bg, stroke, 2));
        return b;
    }

    private void switchLanguage(String lang) {
        if (currentLang.equals(lang)) return;
        if (isRecording.get() || isBusy.get()) {
            Toast.makeText(this, "Vui lòng dừng ghi âm trước khi đổi ngôn ngữ", Toast.LENGTH_SHORT).show();
            return;
        }
        currentLang = lang;
        stylePillButton(btnLangVi, "vi".equals(lang));
        stylePillButton(btnLangEn, "en".equals(lang));
        loadOrDownloadModel();
    }

    private void setStatus(String text, int colorHex) {
        mainHandler.post(() -> {
            tvStatus.setText(text);
            tvStatus.setTextColor(colorHex);
        });
    }

    private void setProgress(boolean visible, int pct) {
        mainHandler.post(() -> {
            progressBar.setVisibility(visible ? View.VISIBLE : View.GONE);
            progressBar.setProgress(Math.max(0, Math.min(100, pct)));
        });
    }

    private void loadOrDownloadModel() {
        if (!isBusy.compareAndSet(false, true)) return;
        final String lang = currentLang;
        setStatus("Đang kiểm tra model (" + lang.toUpperCase() + ")...", Color.parseColor("#FBBF24"));
        setProgress(true, 0);

        worker.execute(() -> {
            try {
                if (modelHandle != 0) {
                    TinyAsrNative.nativeFreeModel(modelHandle);
                    modelHandle = 0;
                }

                if (!modelManager.isReady(lang)) {
                    modelManager.ensureModels(lang, (msg, pct) -> {
                        setStatus(msg, Color.parseColor("#38BDF8"));
                        setProgress(true, pct);
                    });
                }

                setStatus("Đang nạp model " + lang.toUpperCase() + " vào RAM...", Color.parseColor("#FBBF24"));
                setProgress(true, 98);

                File asr = modelManager.getAsrFile(lang);
                File vad = modelManager.getVadFile();
                File para = modelManager.getParaFile();
                String paraPath = para.exists() ? para.getAbsolutePath() : null;

                long handle = TinyAsrNative.nativeLoadModel(asr.getAbsolutePath(), vad.getAbsolutePath(), paraPath);
                if (handle == 0) {
                    String err = TinyAsrNative.nativeLastError();
                    setStatus("Lỗi nạp model: " + err, Color.parseColor("#F87171"));
                } else {
                    modelHandle = handle;
                    String label = "vi".equals(lang) ? "Tiếng Việt" : "English";
                    setStatus("Sẵn sàng Offline (" + label + ") — Nhấn NÓI để bắt đầu", Color.parseColor("#34D399"));
                }
            } catch (Exception e) {
                setStatus("Lỗi tải model: " + e.getMessage(), Color.parseColor("#F87171"));
            } finally {
                setProgress(false, 0);
                isBusy.set(false);
            }
        });
    }

    private void toggleRecording() {
        if (isRecording.get()) {
            isRecording.set(false);
            updateMicUi(false);
            return;
        }
        if (isBusy.get()) {
            Toast.makeText(this, "Model đang tải, vui lòng đợi...", Toast.LENGTH_SHORT).show();
            return;
        }
        if (modelHandle == 0) {
            loadOrDownloadModel();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_RECORD_AUDIO);
            return;
        }
        startRecording();
    }

    private void updateMicUi(boolean recording) {
        mainHandler.post(() -> {
            if (recording) {
                btnMic.setText("DỪNG");
                btnMic.setTextColor(Color.WHITE);
                btnMic.setBackground(circle(Color.parseColor("#DC2626"), Color.parseColor("#FCA5A5"), 3));
            } else {
                btnMic.setText("NÓI");
                btnMic.setTextColor(Color.parseColor("#0B0F19"));
                btnMic.setBackground(circle(Color.parseColor("#F59E0B"), Color.parseColor("#FCD34D"), 2));
            }
        });
    }

    private void startRecording() {
        if (!isRecording.compareAndSet(false, true)) return;
        updateMicUi(true);
        setStatus("Đang nghe (" + currentLang.toUpperCase() + ")...", Color.parseColor("#F87171"));

        final String lang = currentLang;
        final long mHandle = modelHandle;
        final String basePrefix = committedText.length() > 0
                ? committedText.toString().trim() + "\n"
                : "";

        worker.execute(() -> {
            AudioRecord recorder = null;
            long session = 0;
            StringBuilder sessionCommitted = new StringBuilder();
            try {
                int minBuf = AudioRecord.getMinBufferSize(
                        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                int bufSize = Math.max(minBuf * 2, SAMPLE_RATE * 2);

                recorder = new AudioRecord(
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufSize);

                if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                    setStatus("Không thể mở Micro!", Color.parseColor("#F87171"));
                    return;
                }

                session = TinyAsrNative.nativeSessionNew(mHandle, lang, 0, false);
                if (session == 0) {
                    setStatus("Lỗi tạo session: " + TinyAsrNative.nativeLastError(), Color.parseColor("#F87171"));
                    return;
                }

                recorder.startRecording();
                short[] pcm16 = new short[1600]; // 100ms chunks
                float[] pcmF = new float[1600];

                while (isRecording.get()) {
                    int read = recorder.read(pcm16, 0, pcm16.length);
                    if (read > 0) {
                        for (int i = 0; i < read; i++) {
                            pcmF[i] = pcm16[i] / 32768.0f;
                        }
                        String eventsJson = TinyAsrNative.nativeSessionPush(session, pcmF, read);
                        if (eventsJson != null && !eventsJson.isEmpty()) {
                            handleSessionEvents(eventsJson, basePrefix, sessionCommitted);
                        }
                    }
                }

                setStatus("Đang chốt câu...", Color.parseColor("#FBBF24"));
                String finishJson = TinyAsrNative.nativeSessionFinish(session);
                if (finishJson != null && !finishJson.isEmpty()) {
                    handleSessionEvents(finishJson, basePrefix, sessionCommitted);
                }
                synchronized (committedText) {
                    committedText.setLength(0);
                    committedText.append(basePrefix).append(sessionCommitted);
                    partialText = "";
                }
                renderTranscript();
                String label = "vi".equals(lang) ? "Tiếng Việt" : "English";
                setStatus("Sẵn sàng Offline (" + label + ")", Color.parseColor("#34D399"));
            } catch (Exception e) {
                setStatus("Lỗi ghi âm: " + e.getMessage(), Color.parseColor("#F87171"));
            } finally {
                isRecording.set(false);
                updateMicUi(false);
                if (recorder != null) {
                    try {
                        recorder.stop();
                    } catch (Exception ignored) {
                    }
                    recorder.release();
                }
                if (session != 0) {
                    TinyAsrNative.nativeSessionFree(session);
                }
            }
        });
    }

    private void handleSessionEvents(String json, String basePrefix, StringBuilder sessionCommitted) {
        try {
            JSONArray arr = new JSONArray(json);
            boolean changed = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject ev = arr.getJSONObject(i);
                String type = ev.optString("type", "");
                if ("commit".equals(type)) {
                    appendWords(sessionCommitted, ev.optJSONArray("words"));
                    changed = true;
                } else if ("replace".equals(type)) {
                    sessionCommitted.setLength(0);
                    appendWords(sessionCommitted, ev.optJSONArray("words"));
                    changed = true;
                } else if ("partial".equals(type)) {
                    StringBuilder p = new StringBuilder();
                    appendWords(p, ev.optJSONArray("open"));
                    appendWords(p, ev.optJSONArray("tail"));
                    partialText = p.toString();
                    changed = true;
                }
            }
            if (changed) {
                synchronized (committedText) {
                    committedText.setLength(0);
                    committedText.append(basePrefix).append(sessionCommitted);
                }
                renderTranscript();
            }
        } catch (Exception ignored) {
        }
    }

    private void appendWords(StringBuilder sb, JSONArray words) {
        if (words == null) return;
        for (int i = 0; i < words.length(); i++) {
            JSONObject w = words.optJSONObject(i);
            if (w == null) continue;
            String text = w.optString("text", "");
            if (text.isEmpty()) continue;
            boolean join = w.optBoolean("join", false);
            if (sb.length() > 0 && !join && !text.startsWith("\n")) {
                char last = sb.charAt(sb.length() - 1);
                if (last != ' ' && last != '\n') {
                    sb.append(' ');
                }
            }
            sb.append(text);
        }
    }

    private void renderTranscript() {
        final String committed;
        final String partial;
        synchronized (committedText) {
            committed = committedText.toString();
            partial = partialText;
        }
        mainHandler.post(() -> {
            SpannableStringBuilder ssb = new SpannableStringBuilder();
            ssb.append(committed);
            if (partial != null && !partial.isEmpty()) {
                if (ssb.length() > 0 && ssb.charAt(ssb.length() - 1) != ' ' && ssb.charAt(ssb.length() - 1) != '\n') {
                    ssb.append(' ');
                }
                int start = ssb.length();
                ssb.append(partial);
                ssb.setSpan(new ForegroundColorSpan(Color.parseColor("#FBBF24")), start, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new StyleSpan(Typeface.ITALIC), start, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            tvTranscript.setText(ssb);
            scrollView.post(() -> scrollView.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void pickAudioFile() {
        if (isRecording.get() || isBusy.get()) {
            Toast.makeText(this, "Đang bận xử lý, vui lòng đợi...", Toast.LENGTH_SHORT).show();
            return;
        }
        if (modelHandle == 0) {
            Toast.makeText(this, "Model chưa sẵn sàng!", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        startActivityForResult(intent, REQ_PICK_AUDIO);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_AUDIO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            transcribeAudioUri(data.getData());
        }
    }

    private void transcribeAudioUri(Uri uri) {
        if (!isBusy.compareAndSet(false, true)) return;
        final String lang = currentLang;
        final long mHandle = modelHandle;
        setStatus("Đang giải mã & gỡ băng file âm thanh...", Color.parseColor("#38BDF8"));
        setProgress(true, 10);

        worker.execute(() -> {
            MediaExtractor extractor = null;
            MediaCodec codec = null;
            long fileHandle = 0;
            try {
                extractor = new MediaExtractor();
                extractor.setDataSource(this, uri, null);

                int audioTrack = -1;
                MediaFormat format = null;
                for (int i = 0; i < extractor.getTrackCount(); i++) {
                    MediaFormat f = extractor.getTrackFormat(i);
                    String mime = f.getString(MediaFormat.KEY_MIME);
                    if (mime != null && mime.startsWith("audio/")) {
                        audioTrack = i;
                        format = f;
                        break;
                    }
                }
                if (audioTrack < 0 || format == null) {
                    setStatus("Không tìm thấy track âm thanh trong file!", Color.parseColor("#F87171"));
                    return;
                }

                extractor.selectTrack(audioTrack);
                String mime = format.getString(MediaFormat.KEY_MIME);
                int srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);

                codec = MediaCodec.createDecoderByType(mime);
                codec.configure(format, null, null, 0);
                codec.start();

                fileHandle = TinyAsrNative.nativeFileNew(mHandle, lang, 0);
                if (fileHandle == 0) {
                    setStatus("Lỗi tạo bộ gỡ băng: " + TinyAsrNative.nativeLastError(), Color.parseColor("#F87171"));
                    return;
                }

                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                boolean inputDone = false;
                boolean outputDone = false;
                double resamplePos = 0.0;
                double step = (double) srcRate / (double) SAMPLE_RATE;

                StringBuilder fileText = new StringBuilder();
                if (committedText.length() > 0) {
                    fileText.append(committedText.toString().trim()).append("\n\n");
                }

                while (!outputDone) {
                    if (!inputDone) {
                        int inIdx = codec.dequeueInputBuffer(10000);
                        if (inIdx >= 0) {
                            ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                            int sampleSize = extractor.readSampleData(inBuf, 0);
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone = true;
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.getSampleTime(), 0);
                                extractor.advance();
                            }
                        }
                    }

                    int outIdx = codec.dequeueOutputBuffer(info, 10000);
                    if (outIdx >= 0) {
                        if (info.size > 0) {
                            ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                            outBuf.position(info.offset);
                            outBuf.limit(info.offset + info.size);
                            ShortBuffer sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                            int totalShorts = sb.remaining();
                            int frames = totalShorts / channels;
                            if (frames > 0) {
                                float[] mono = new float[frames];
                                for (int f = 0; f < frames; f++) {
                                    float sum = 0f;
                                    for (int c = 0; c < channels; c++) {
                                        sum += sb.get() / 32768.0f;
                                    }
                                    mono[f] = sum / channels;
                                }

                                if (srcRate == SAMPLE_RATE) {
                                    TinyAsrNative.nativeFilePush(fileHandle, mono, frames);
                                } else {
                                    int estOut = (int) Math.ceil(frames / step) + 2;
                                    float[] resampled = new float[estOut];
                                    int outCount = 0;
                                    while (resamplePos < frames && outCount < estOut) {
                                        int idx0 = (int) resamplePos;
                                        int idx1 = Math.min(idx0 + 1, frames - 1);
                                        float frac = (float) (resamplePos - idx0);
                                        resampled[outCount++] = mono[idx0] * (1f - frac) + mono[idx1] * frac;
                                        resamplePos += step;
                                    }
                                    resamplePos -= frames;
                                    if (outCount > 0) {
                                        TinyAsrNative.nativeFilePush(fileHandle, resampled, outCount);
                                    }
                                }
                                drainFile(fileHandle, fileText);
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true;
                        }
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat outFmt = codec.getOutputFormat();
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                            step = (double) srcRate / (double) SAMPLE_RATE;
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        }
                    }
                }

                TinyAsrNative.nativeFileFinish(fileHandle);
                drainFile(fileHandle, fileText);
                setStatus("Gỡ băng file hoàn tất!", Color.parseColor("#34D399"));
            } catch (Exception e) {
                setStatus("Lỗi đọc file: " + e.getMessage(), Color.parseColor("#F87171"));
            } finally {
                if (fileHandle != 0) TinyAsrNative.nativeFileFree(fileHandle);
                if (codec != null) {
                    try {
                        codec.stop();
                    } catch (Exception ignored) {
                    }
                    codec.release();
                }
                if (extractor != null) extractor.release();
                setProgress(false, 0);
                isBusy.set(false);
            }
        });
    }

    private void drainFile(long fileHandle, StringBuilder fileText) {
        while (true) {
            String json = TinyAsrNative.nativeFileNext(fileHandle);
            if (json == null || json.isEmpty()) break;
            try {
                JSONArray words = new JSONArray(json);
                appendWords(fileText, words);
                synchronized (committedText) {
                    committedText.setLength(0);
                    committedText.append(fileText);
                    partialText = "";
                }
                renderTranscript();
            } catch (Exception ignored) {
            }
        }
    }

    private void copyTranscript() {
        String text = tvTranscript.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "Chưa có văn bản để sao chép", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("TinyASR", text));
            Toast.makeText(this, "Đã sao chép văn bản!", Toast.LENGTH_SHORT).show();
        }
    }

    private void clearTranscript() {
        synchronized (committedText) {
            committedText.setLength(0);
            partialText = "";
        }
        renderTranscript();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_RECORD_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startRecording();
            } else {
                Toast.makeText(this, "Cần cấp quyền Micro để nhận dạng giọng nói", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isRecording.set(false);
        worker.shutdownNow();
        if (modelHandle != 0) {
            TinyAsrNative.nativeFreeModel(modelHandle);
            modelHandle = 0;
        }
    }
}
