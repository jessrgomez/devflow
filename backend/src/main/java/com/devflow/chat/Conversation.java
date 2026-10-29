package com.devflow.chat;

/**
 * A channel or a ticket discussion (the conversation of one task):
 *   { type: 'channel', id: 'c-web-general' }   { type: 'ticket', id: 't-142' }
 */
public record Conversation(String type, String id) {

    public static final String CHANNEL = "channel";
    public static final String TICKET = "ticket";

    public static Conversation channel(String channelId) {
        return new Conversation(CHANNEL, channelId);
    }

    public static Conversation ticket(String taskId) {
        return new Conversation(TICKET, taskId);
    }
}
