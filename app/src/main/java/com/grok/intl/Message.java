package com.grok.intl;

/** 一条对话消息 */
public class Message {
    public final String role;
    public final String content;

    public Message(String role, String content) {
        this.role = role;
        this.content = content;
    }
}
