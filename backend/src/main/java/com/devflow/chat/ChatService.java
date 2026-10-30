package com.devflow.chat;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.chat.ChatResponses.ChannelResponse;
import com.devflow.chat.ChatResponses.ChannelSummaryResponse;
import com.devflow.chat.ChatResponses.ConversationResponse;
import com.devflow.chat.ChatResponses.DiscussionResponse;
import com.devflow.chat.ChatResponses.MessageResponse;
import com.devflow.chat.ChatResponses.PostedMessageResponse;
import com.devflow.chat.ChatResponses.ReadResponse;
import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import com.devflow.task.Task;
import com.devflow.task.TaskService;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Team Chat: channels, ticket discussions, messages and read markers. Posting
 * works out who a message mentions and notifies:
 *   - everyone mentioned
 *   - in a ticket discussion, the task's assignee too (unless already notified)
 */
@Service
public class ChatService {

    static final int MESSAGE_MAX = 2000;
    private static final int EXCERPT_LENGTH = 140;

    /** A conversation with what messages and notifications need to know about it. */
    private record ConversationInfo(Conversation conversation, String projectId, String label, Task task,
            Channel channel) {

        NotificationSubject subject(String messageId) {
            return task != null
                    ? NotificationSubject.ticketMessage(task.getId(), task.getKey(), messageId)
                    : NotificationSubject.channelMessage(channel.getId(), channel.getName(), messageId);
        }
    }

    private final ChannelRepository channels;
    private final MessageRepository messages;
    private final ReadMarkerRepository readMarkers;
    private final ProjectService projects;
    private final TaskService tasks;
    private final UserRepository users;
    private final ActivityService activity;
    private final NotificationService notifications;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final AccessPolicy access;
    private final LiveUpdates live;

    public ChatService(ChannelRepository channels, MessageRepository messages, ReadMarkerRepository readMarkers,
            ProjectService projects, TaskService tasks, UserRepository users, ActivityService activity,
            NotificationService notifications, CurrentUser currentUser, TimeSource time, AccessPolicy access,
            LiveUpdates live) {
        this.channels = channels;
        this.messages = messages;
        this.readMarkers = readMarkers;
        this.projects = projects;
        this.tasks = tasks;
        this.users = users;
        this.activity = activity;
        this.notifications = notifications;
        this.currentUser = currentUser;
        this.time = time;
        this.access = access;
        this.live = live;
    }

    /** The project's channels, oldest first, with your unread counts. */
    @Transactional(readOnly = true)
    public List<ChannelSummaryResponse> channels(String projectId) {
        projects.requireVisible(projectId);
        Map<String, MessageRepository.ConversationStats> stats = statsByConversation(projectId);
        Map<String, Long> mentions = unreadMentionsByConversation(projectId);
        return channels.findByProjectIdOrderByCreatedAtAsc(projectId).stream()
                .map(channel -> {
                    String key = key(Conversation.channel(channel.getId()));
                    MessageRepository.ConversationStats stat = stats.get(key);
                    return new ChannelSummaryResponse(channel.getId(), channel.getProjectId(), channel.getName(),
                            channel.getDescription(), channel.getCreatedById(), channel.getCreatedAt(),
                            stat == null ? 0 : stat.messageCount(), stat == null ? null : stat.lastMessageAt(),
                            stat == null ? 0 : stat.unreadCount(), mentions.getOrDefault(key, 0L));
                })
                .toList();
    }

    /** Tasks in the project that have messages, most recently active first. */
    @Transactional(readOnly = true)
    public List<DiscussionResponse> discussions(String projectId) {
        projects.requireVisible(projectId);
        Map<String, Long> mentions = unreadMentionsByConversation(projectId);
        return messages.findStats(projectId, currentUser.id()).stream()
                .filter(stat -> Conversation.TICKET.equals(stat.conversationType()))
                .sorted(Comparator.comparing(MessageRepository.ConversationStats::lastMessageAt).reversed())
                .map(stat -> new DiscussionResponse(stat.conversationId(), stat.messageCount(), stat.lastMessageAt(),
                        stat.unreadCount(),
                        mentions.getOrDefault(key(Conversation.ticket(stat.conversationId())), 0L)))
                .toList();
    }

    @Transactional(readOnly = true)
    public ConversationResponse conversation(Conversation conversation) {
        find(conversation);
        List<MessageResponse> list = messages
                .findByConversationTypeAndConversationIdOrderByCreatedAtAsc(conversation.type(), conversation.id())
                .stream().map(MessageResponse::from).toList();
        return new ConversationResponse(list, readMarkerAt(conversation));
    }

    /** Posts a message as the signed-in user. */
    @Transactional
    public PostedMessageResponse post(Conversation conversation, String text) {
        ConversationInfo info = find(conversation);
        Project project = projects.require(info.projectId());
        access.requireWorkIn(project, "Only members of this project can post here.");
        String body = Text.trim(text);
        if (body.isEmpty()) {
            throw ValidationException.of("body", "Write a message first.");
        }
        if (body.length() > MESSAGE_MAX) {
            throw ValidationException.of("body", "Messages can be up to " + MESSAGE_MAX + " characters.");
        }

        Map<String, User> membersById = users.findAllByIdAsMap(project.getMemberIds());
        // Removed people stay on old messages but can't be mentioned (or notified) any more.
        List<User> members = project.getMemberIds().stream().map(membersById::get)
                .filter(member -> member != null && !member.isRemoved()).toList();
        List<String> mentionIds = Mentions.find(body, members, User::getName).stream().map(User::getId).toList();
        Message message = messages.save(new Message(Ids.newId("m"), info.projectId(), conversation, currentUser.id(),
                body, mentionIds, time.now()));
        setReadMarker(conversation, message.getCreatedAt());
        live.messagePosted(MessageResponse.from(message));

        String excerpt = Text.truncate(body, EXCERPT_LENGTH);
        NotificationSubject subject = info.subject(message.getId());
        Set<String> notified = new LinkedHashSet<>();
        for (String userId : mentionIds) {
            boolean sent = notifications.notify(userId, "mention", info.projectId(),
                    info.task() != null ? "mentioned you in the discussion on" : "mentioned you in", info.label(),
                    excerpt, subject);
            if (sent) {
                notified.add(userId);
            }
        }
        if (info.task() != null) {
            String assigneeId = info.task().getAssigneeId();
            if (assigneeId != null && !notified.contains(assigneeId)
                    && notifications.notify(assigneeId, "discussion", info.projectId(), "replied in the discussion on",
                            info.task().getKey(), excerpt, subject)) {
                notified.add(assigneeId);
            }
            activity.record(info.projectId(), "comment", "commented on", info.task().getKey(), null, excerpt);
        }
        return new PostedMessageResponse(MessageResponse.from(message), List.copyOf(notified));
    }

    /** Marks the conversation read up to now, and your notifications about it too. */
    @Transactional
    public ReadResponse markRead(Conversation conversation) {
        ConversationInfo info = find(conversation);
        Instant now = time.now();
        setReadMarker(conversation, now);
        notifications.markConversationRead(conversation.type(), conversation.id());
        live.conversationRead(currentUser.id(), info.projectId(), conversation.type(), conversation.id(), now);
        return new ReadResponse(now);
    }

    @Transactional
    public ChannelResponse createChannel(String projectId, String rawName, String rawDescription) {
        access.requireWorkIn(projects.requireForUpdate(projectId), "Only members of this project can add channels.");
        String name = Text.trim(rawName);
        String description = Text.trim(rawDescription);
        List<String> existingNames = channels.findByProjectIdOrderByCreatedAtAsc(projectId).stream()
                .map(Channel::getName).toList();
        ChannelValidator.validate(name, description, existingNames).throwIfAny();

        Channel channel = channels.save(new Channel(Ids.newId("c"), projectId, name, description, currentUser.id(),
                time.now()));
        setReadMarker(Conversation.channel(channel.getId()), channel.getCreatedAt());
        activity.record(projectId, "created", "created the channel", "#" + channel.getName(), null);
        ChannelResponse saved = ChannelResponse.from(channel);
        live.channelCreated(saved);
        return saved;
    }

    /** The conversation, if the signed-in user may see its project (404 / 403 otherwise). */
    private ConversationInfo find(Conversation conversation) {
        if (Conversation.CHANNEL.equals(conversation.type())) {
            Channel channel = channels.findById(conversation.id())
                    .orElseThrow(() -> new NotFoundException("This channel no longer exists."));
            projects.requireVisible(channel.getProjectId());
            return new ConversationInfo(conversation, channel.getProjectId(), "#" + channel.getName(), null, channel);
        }
        Task task = tasks.requireVisible(conversation.id());
        return new ConversationInfo(conversation, task.getProjectId(), task.getKey(), task, null);
    }

    private Instant readMarkerAt(Conversation conversation) {
        return readMarkers.findById(ReadMarker.Key.of(currentUser.id(), conversation))
                .map(ReadMarker::getLastReadAt)
                .orElse(null);
    }

    private void setReadMarker(Conversation conversation, Instant lastReadAt) {
        ReadMarker.Key key = ReadMarker.Key.of(currentUser.id(), conversation);
        readMarkers.findById(key).ifPresentOrElse(
                marker -> marker.setLastReadAt(lastReadAt),
                () -> readMarkers.save(new ReadMarker(key, lastReadAt)));
    }

    private Map<String, MessageRepository.ConversationStats> statsByConversation(String projectId) {
        return messages.findStats(projectId, currentUser.id()).stream()
                .collect(Collectors.toMap(stat -> key(new Conversation(stat.conversationType(), stat.conversationId())),
                        Function.identity()));
    }

    private Map<String, Long> unreadMentionsByConversation(String projectId) {
        return messages.findUnreadMentions(projectId, currentUser.id()).stream()
                .collect(Collectors.toMap(count -> key(new Conversation(count.conversationType(),
                        count.conversationId())), MessageRepository.MentionCount::count));
    }

    /** "channel:c-web-general", as conversationKey() in src/utils/chatMessages.js. */
    private static String key(Conversation conversation) {
        return conversation.type() + ":" + conversation.id();
    }
}
