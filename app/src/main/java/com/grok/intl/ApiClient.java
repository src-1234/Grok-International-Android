package com.grok.intl;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.List;

/**
 * Pollinations AI 的 OpenAI 兼容接口客户端（模型走 xAI Grok）。
 * 密钥内置在应用内，不需要用户配置。
 */
public class ApiClient {

    private static final String ENDPOINT = "https://gen.pollinations.ai/v1/chat/completions";

    // 内置访问密钥（base64 存放，避免明文裸奔）
    private static final String TOKEN_B64 = "c2tfRDJxaFlTWUpTZUc2dDVucml5MFBiTWVERENRdHNvQmg=";

    private static String token() {
        return new String(Base64.decode(TOKEN_B64, Base64.DEFAULT)).trim();
    }

    public interface Callback {
        void onDelta(String delta);

        void onDone();

        void onError(String message);
    }

    public static void send(final List<Message> history, final String model, final Callback cb) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                doSend(history, model, cb);
            }
        }, "grok-api");
        t.setDaemon(true);
        t.start();
    }

    private static void doSend(List<Message> history, String model, Callback cb) {
        HttpURLConnection conn = null;
        try {
            JSONArray arr = new JSONArray();
            for (Message m : history) {
                JSONObject o = new JSONObject();
                o.put("role", m.role);
                o.put("content", m.content);
                arr.put(o);
            }
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("messages", arr);
            body.put("stream", true);
            body.put("private", true);
            body.put("referrer", "grok-android");

            conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(180000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "text/event-stream");
            conn.setRequestProperty("Authorization", "Bearer " + token());
            conn.setRequestProperty("User-Agent", "GrokAndroid/1.0 (Android)");

            OutputStream os = conn.getOutputStream();
            os.write(body.toString().getBytes("UTF-8"));
            os.flush();
            os.close();

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String err = readAll(conn.getErrorStream());
                String friendly = extractError(err);
                cb.onError("请求失败 (HTTP " + code + ")" + (friendly.isEmpty() ? "" : "\n" + friendly));
                return;
            }

            String ctype = conn.getContentType();
            boolean sse = ctype != null && ctype.toLowerCase().contains("event-stream");

            BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), "UTF-8"));
            StringBuilder plain = new StringBuilder();
            String line;
            boolean gotDelta = false;

            while ((line = br.readLine()) != null) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                if (t.startsWith("data:")) {
                    t = t.substring(5).trim();
                    if (t.isEmpty()) continue;
                    if ("[DONE]".equals(t)) break;
                    String piece = pickContent(t);
                    if (piece != null && piece.length() > 0) {
                        gotDelta = true;
                        cb.onDelta(piece);
                    }
                } else if (!sse) {
                    plain.append(line).append('\n');
                }
            }
            br.close();

            if (!gotDelta && plain.length() > 0) {
                String whole = plain.toString();
                String piece = pickContent(whole);
                if (piece == null) piece = whole.trim();
                if (piece.length() > 0) cb.onDelta(piece);
            }
            cb.onDone();
        } catch (UnknownHostException e) {
            cb.onError("网络连接失败，请检查网络后重试");
        } catch (SocketTimeoutException e) {
            cb.onError("请求超时，请重试");
        } catch (Throwable e) {
            String m = e.getMessage();
            cb.onError("出错了：" + (m == null ? e.getClass().getSimpleName() : m));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 从流式分片或完整响应里取出正文 */
    private static String pickContent(String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (o.has("error")) {
                JSONObject e = o.optJSONObject("error");
                if (e != null) return "\u26a0 " + e.optString("message", "");
                return "\u26a0 " + o.optString("error");
            }
            JSONArray choices = o.optJSONArray("choices");
            if (choices == null || choices.length() == 0) return null;
            JSONObject c0 = choices.optJSONObject(0);
            if (c0 == null) return null;
            JSONObject node = c0.optJSONObject("delta");
            if (node == null) node = c0.optJSONObject("message");
            if (node == null) return null;
            return node.optString("content", "");
        } catch (Exception e) {
            return null;
        }
    }

    private static String extractError(String raw) {
        if (raw == null) return "";
        try {
            JSONObject o = new JSONObject(raw);
            JSONObject e = o.optJSONObject("error");
            if (e != null) return e.optString("message", raw);
            return o.optString("message", raw);
        } catch (Exception ignore) {
            return raw.length() > 300 ? raw.substring(0, 300) : raw;
        }
    }

    private static String readAll(InputStream in) {
        if (in == null) return "";
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String l;
            while ((l = br.readLine()) != null) sb.append(l).append('\n');
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
