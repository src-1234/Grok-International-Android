package com.grok.intl;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Grok（国际版）安卓客户端。
 * 首次启动页与参考图一致：logo + 输入框居中；发送后输入框落到屏幕底部并进入对话。
 */
public class MainActivity extends Activity {

    private static final int REQ_MIC = 21;
    private static final int REQ_SPEECH = 22;

    private static final String M_AUTO = "x-ai/grok-4.20";
    private static final String M_47 = "x-ai/grok-4.7";
    private static final String M_46 = "x-ai/grok-4.6";
    private static final String M_43 = "x-ai/grok-4.3";

    private FrameLayout root;
    private LinearLayout hero;
    private LinearLayout composer;
    private FrameLayout dock;
    private ScrollView chatScroll;
    private LinearLayout msgContainer;
    private LinearLayout header;
    private EditText input;
    private ImageView iconWave;
    private ImageView iconSend;
    private TextView autoLabel;

    private final List<Message> history = new ArrayList<Message>();
    private String model = M_AUTO;
    private String modelLabel = "Auto";
    private boolean streaming = false;
    private boolean chatting = false;
    private int insetTop = 0;
    private int insetBottom = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        root = (FrameLayout) findViewById(R.id.root);
        hero = (LinearLayout) findViewById(R.id.hero);
        composer = (LinearLayout) findViewById(R.id.composer);
        dock = (FrameLayout) findViewById(R.id.dock);
        chatScroll = (ScrollView) findViewById(R.id.chatScroll);
        msgContainer = (LinearLayout) findViewById(R.id.msgContainer);
        header = (LinearLayout) findViewById(R.id.header);
        input = (EditText) findViewById(R.id.input);
        iconWave = (ImageView) findViewById(R.id.iconWave);
        iconSend = (ImageView) findViewById(R.id.iconSend);
        autoLabel = (TextView) findViewById(R.id.autoLabel);

        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(getResources().getColor(R.color.bg));
            getWindow().setNavigationBarColor(getResources().getColor(R.color.bg));
        }

        applyInsets();

        // 回车发送
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEND
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN
                        && !event.isShiftPressed())) {
                    send();
                    return true;
                }
                return false;
            }
        });

        // 有文字时麦克风按钮变成发送按钮
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                boolean has = s.toString().trim().length() > 0;
                iconWave.setVisibility(has ? View.GONE : View.VISIBLE);
                iconSend.setVisibility(has ? View.VISIBLE : View.GONE);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        findViewById(R.id.btnAction).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (input.getText().toString().trim().length() > 0) {
                    send();
                } else {
                    startVoice();
                }
            }
        });

        findViewById(R.id.modelRow).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showModelMenu(v);
            }
        });

        findViewById(R.id.btnClip).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toast("当前版本暂不支持发送附件");
            }
        });
    }

    private void applyInsets() {
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                insetTop = insets.getSystemWindowInsetTop();
                insetBottom = insets.getSystemWindowInsetBottom();
                header.setPadding(0, insetTop, 0, 0);
                if (header.getLayoutParams() != null) {
                    header.getLayoutParams().height = dp(56) + insetTop;
                    header.requestLayout();
                }
                chatScroll.setPadding(0, dp(56) + insetTop, 0, dp(120) + insetBottom);
                return insets;
            }
        });
    }

    // ------------------------------------------------------------------ 发送

    private void send() {
        String text = input.getText().toString().trim();
        if (text.length() == 0 || streaming) return;

        enterChatMode();
        input.setText("");

        addUserBubble(text);
        history.add(new Message("user", text));

        final TextView ai = addAiBubble();
        final StringBuilder acc = new StringBuilder();
        streaming = true;

        ApiClient.send(new ArrayList<Message>(history), model, new ApiClient.Callback() {
            @Override
            public void onDelta(String delta) {
                acc.append(delta);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        ai.setText(acc.toString());
                        scrollDown();
                    }
                });
            }

            @Override
            public void onDone() {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        streaming = false;
                        String full = acc.toString().trim();
                        if (full.length() == 0) {
                            ai.setText("（没有收到内容，再试一次？）");
                            ai.setTextColor(getResources().getColor(R.color.hint));
                        } else {
                            ai.setText(full);
                            history.add(new Message("assistant", full));
                        }
                        scrollDown();
                    }
                });
            }

            @Override
            public void onError(final String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        streaming = false;
                        ai.setText(message);
                        ai.setTextColor(Color.parseColor("#C0392B"));
                        scrollDown();
                    }
                });
            }
        });
    }

    private void enterChatMode() {
        if (chatting) return;
        chatting = true;

        hero.removeView(composer);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(16);
        lp.bottomMargin = dp(10) + insetBottom;
        lp.gravity = Gravity.BOTTOM;
        dock.addView(composer, lp);

        hero.setVisibility(View.GONE);
        dock.setVisibility(View.VISIBLE);
        header.setVisibility(View.VISIBLE);
        chatScroll.setVisibility(View.VISIBLE);

        chatScroll.setAlpha(0f);
        chatScroll.animate().alpha(1f).setDuration(220).start();

        dock.post(new Runnable() {
            @Override
            public void run() {
                chatScroll.setPadding(0, dp(56) + insetTop, 0, dock.getHeight() + dp(18));
            }
        });
    }

    // ------------------------------------------------------------------ 气泡

    private TextView addUserBubble(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(15f);
        tv.setTextColor(getResources().getColor(R.color.ink));
        tv.setBackgroundResource(R.drawable.bg_user_bubble);
        int p = dp(14);
        tv.setPadding(p, dp(10), p, dp(10));
        tv.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.END;
        lp.topMargin = dp(14);
        lp.leftMargin = dp(44);
        msgContainer.addView(tv, lp);
        scrollDown();
        return tv;
    }

    private TextView addAiBubble() {
        TextView tv = new TextView(this);
        tv.setText("");
        tv.setTextSize(15f);
        tv.setTextColor(getResources().getColor(R.color.ink));
        tv.setLineSpacing(dp(5), 1f);
        tv.setMovementMethod(LinkMovementMethod.getInstance());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        lp.rightMargin = dp(6);
        msgContainer.addView(tv, lp);
        scrollDown();
        return tv;
    }

    private void scrollDown() {
        chatScroll.post(new Runnable() {
            @Override
            public void run() {
                chatScroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    // ------------------------------------------------------------------ 模型切换

    private void showModelMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "Auto · Grok 4.20");
        pm.getMenu().add(0, 2, 1, "Grok 4.7");
        pm.getMenu().add(0, 3, 2, "Grok 4.6");
        pm.getMenu().add(0, 4, 3, "Grok 4.3");
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(android.view.MenuItem item) {
                switch (item.getItemId()) {
                    case 1:
                        model = M_AUTO;
                        modelLabel = "Auto";
                        break;
                    case 2:
                        model = M_47;
                        modelLabel = "4.7";
                        break;
                    case 3:
                        model = M_46;
                        modelLabel = "4.6";
                        break;
                    case 4:
                        model = M_43;
                        modelLabel = "4.3";
                        break;
                }
                autoLabel.setText(modelLabel);
                return true;
            }
        });
        pm.show();
    }

    // ------------------------------------------------------------------ 语音输入

    private void startVoice() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toString());
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "说点什么…");
        try {
            startActivityForResult(i, REQ_SPEECH);
        } catch (ActivityNotFoundException e) {
            toast("这台设备没有可用的语音识别服务");
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startVoice();
            } else {
                toast("需要麦克风权限才能语音输入");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SPEECH && resultCode == RESULT_OK && data != null) {
            ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) {
                input.setText(r.get(0));
                input.setSelection(input.getText().length());
            }
        }
    }

    // ------------------------------------------------------------------ 小工具

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        if (input.isFocused()) {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && imm.isAcceptingText()) {
                imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
                input.clearFocus();
                return;
            }
        }
        super.onBackPressed();
    }
}
