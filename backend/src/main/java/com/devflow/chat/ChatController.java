package com.devflow.chat;

import com.devflow.chat.ChatResponses.ChannelResponse;
import com.devflow.chat.ChatResponses.ChannelSummaryResponse;
import com.devflow.chat.ChatResponses.ConversationResponse;
import com.devflow.chat.ChatResponses.DiscussionResponse;
import com.devflow.chat.ChatResponses.PostedMessageResponse;
import com.devflow.chat.ChatResponses.ReadResponse;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * chatService.js. Channels and ticket discussions have the same message
 * endpoints: /api/channels/{channelId}/... and /api/tasks/{taskId}/...
 */
@RestController
@RequestMapping("/api")
public class ChatController {

    /** isPrivate and memberIds are optional: a public channel by default; a private one starts with you and memberIds. */
    public record ChannelRequest(String name, String description, Boolean isPrivate, List<String> memberIds) {
    }

    public record ChannelMembersRequest(List<String> memberIds) {
    }

    public record MessageRequest(String body) {
    }

    private final ChatService chat;

    public ChatController(ChatService chat) {
        this.chat = chat;
    }

    @GetMapping("/projects/{projectId}/channels")
    public List<ChannelSummaryResponse> channels(@PathVariable String projectId) {
        return chat.channels(projectId);
    }

    @PostMapping("/projects/{projectId}/channels")
    @ResponseStatus(HttpStatus.CREATED)
    public ChannelResponse createChannel(@PathVariable String projectId, @RequestBody ChannelRequest request) {
        return chat.createChannel(projectId, request.name(), request.description(),
                Boolean.TRUE.equals(request.isPrivate()), request.memberIds());
    }

    /** A private channel's members: { memberIds }. Its members change it; leaving yourself out leaves it. */
    @PutMapping("/channels/{channelId}/members")
    public ChannelResponse updateChannelMembers(@PathVariable String channelId,
            @RequestBody ChannelMembersRequest request) {
        return chat.updateChannelMembers(channelId, request.memberIds());
    }

    @GetMapping("/projects/{projectId}/discussions")
    public List<DiscussionResponse> discussions(@PathVariable String projectId) {
        return chat.discussions(projectId);
    }

    @GetMapping("/channels/{channelId}/messages")
    public ConversationResponse channelMessages(@PathVariable String channelId) {
        return chat.conversation(Conversation.channel(channelId));
    }

    @PostMapping("/channels/{channelId}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public PostedMessageResponse postToChannel(@PathVariable String channelId, @RequestBody MessageRequest request) {
        return chat.post(Conversation.channel(channelId), request.body());
    }

    @PutMapping("/channels/{channelId}/read")
    public ReadResponse readChannel(@PathVariable String channelId) {
        return chat.markRead(Conversation.channel(channelId));
    }

    @GetMapping("/tasks/{taskId}/messages")
    public ConversationResponse ticketMessages(@PathVariable String taskId) {
        return chat.conversation(Conversation.ticket(taskId));
    }

    @PostMapping("/tasks/{taskId}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public PostedMessageResponse postToTicket(@PathVariable String taskId, @RequestBody MessageRequest request) {
        return chat.post(Conversation.ticket(taskId), request.body());
    }

    @PutMapping("/tasks/{taskId}/read")
    public ReadResponse readTicket(@PathVariable String taskId) {
        return chat.markRead(Conversation.ticket(taskId));
    }
}
