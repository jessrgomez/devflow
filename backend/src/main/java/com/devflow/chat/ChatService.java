package com.devflow.chat;

import com.devflow.task.TaskMeta;
import com.devflow.activity.ActivityService;
import com.devflow.audit.AuditService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.chat.ChatResponses.ChannelResponse;
import com.devflow.chat.ChatResponses.ChannelSummaryResponse;
import com.devflow.chat.ChatResponses.ConversationResponse;
import com.devflow.chat.ChatResponses.DiscussionResponse;
import com.devflow.chat.ChatResponses.MessageResponse;
import com.devflow.chat.ChatResponses.PostedMessageResponse;
import com.devflow.chat.ChatResponses.ReadResponse;
import com.devflow.common.CurrentUser;
import com.devflow.common.FieldErrors;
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
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Team Chat: channels, ticket discussions, messages and read markers. Posting
 * works out who a message mentions and notifies:
 *   - everyone mentioned
 *   - in a ticket discussion, the task's assignee too (unless already notified)
 *
 * Who sees what: everyone who can see the project reads its public channels and ticket
 * discussions. A private channel is only for its members, whatever their workspace role (an
 * admin who isn't a member doesn't see it): to anyone else it doesn't exist (404), it isn't
 * listed, its messages aren't sent to them live, it isn't in the activity feed, and only its
 * members can be mentioned in it. Its members change who is in it.
 */
@Service
public class ChatService {

    static final int MESSAGE_MAX = 2000;
    private static final int EXCERPT_LENGTH = 140;
    /** The project group's channel name (in links); Team Chat shows the project's name instead. */
    static final String PROJECT_GROUP_NAME = "general";
    private static final String PROJECT_GROUP_DESCRIPTION =
            "Project announcements, collaboration and project-related discussions.";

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
    private final AuditService audit;

    public ChatService(ChannelRepository channels, MessageRepository messages, ReadMarkerRepository readMarkers,
            ProjectService projects, TaskService tasks, UserRepository users, ActivityService activity,
            NotificationService notifications, CurrentUser currentUser, TimeSource time, AccessPolicy access,
            LiveUpdates live, AuditService audit) {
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
        this.audit = audit;
    }

    /** The project's channels you can see (public ones, and private ones you're in), oldest first, with your unread counts. */
    @Transactional(readOnly = true)
    public List<ChannelSummaryResponse> channels(String projectId) {
        projects.requireVisible(projectId, ProjectPermission.VIEW_CHAT);
        Map<String, MessageRepository.ConversationStats> stats = statsByConversation(projectId);
        Map<String, Long> mentions = unreadMentionsByConversation(projectId);
        return channels.findByProjectIdOrderByCreatedAtAsc(projectId).stream()
                .filter(channel -> channel.isOpenTo(currentUser.id()))
                .map(channel -> {
                    String key = key(Conversation.channel(channel.getId()));
                    MessageRepository.ConversationStats stat = stats.get(key);
                    return new ChannelSummaryResponse(channel.getId(), channel.getProjectId(), channel.getName(),
                            channel.getDescription(), channel.isPrivate(), channel.isProjectGroup(),
                            ChatResponses.sortedMembers(channel),
                            channel.getCreatedById(), channel.getCreatedAt(),
                            stat == null ? 0 : stat.messageCount(), stat == null ? null : stat.lastMessageAt(),
                            stat == null ? 0 : stat.unreadCount(), mentions.getOrDefault(key, 0L));
                })
                .toList();
    }

    /** Tasks in the project that have messages, most recently active first. */
    @Transactional(readOnly = true)
    public List<DiscussionResponse> discussions(String projectId) {
        Project project = projects.requireVisible(projectId, ProjectPermission.VIEW_CHAT);
        boolean seesBugs = access.has(project, ProjectPermission.VIEW_BUGS);
        Map<String, Long> mentions = unreadMentionsByConversation(projectId);
        return messages.findStats(projectId, currentUser.id()).stream()
                .filter(stat -> Conversation.TICKET.equals(stat.conversationType()))
                // A bug's discussion is the bug's: only with Issues & Bugs.
                .filter(stat -> seesBugs || tasks.find(stat.conversationId())
                        .map(task -> !TaskMeta.BUG.equals(task.getType())).orElse(true))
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
        access.require(project, ProjectPermission.CHAT, "You can’t post in this project.");
        String body = Text.trim(text);
        if (body.isEmpty()) {
            throw ValidationException.of("body", "Write a message first.");
        }
        if (body.length() > MESSAGE_MAX) {
            throw ValidationException.of("body", "Messages can be up to " + MESSAGE_MAX + " characters.");
        }

        Map<String, User> membersById = users.findAllByIdAsMap(project.getMemberIds());
        // Deactivated and removed people stay on old messages but can't be mentioned (or notified) any more.
        // In a private channel, only its members can be mentioned: nobody else is told what it says.
        List<User> members = project.getMemberIds().stream().map(membersById::get)
                .filter(member -> member != null && member.isActive() && !member.isRemoved())
                .filter(member -> info.channel() == null || info.channel().isOpenTo(member.getId()))
                .toList();
        List<String> mentionIds = Mentions.find(body, members, User::getName).stream().map(User::getId).toList();
        Message message = messages.save(new Message(Ids.newId("m"), info.projectId(), conversation, currentUser.id(),
                body, mentionIds, time.now()));
        setReadMarker(conversation, message.getCreatedAt());
        live.messagePosted(MessageResponse.from(message),
                info.channel() == null ? null : ChannelResponse.from(info.channel()));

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

    /**
     * Adds a channel. A private one starts with its creator and the chosen project members
     * (memberIds is ignored for a public channel, which is open to the whole project).
     */
    @Transactional
    public ChannelResponse createChannel(String projectId, String rawName, String rawDescription, boolean isPrivate,
            List<String> memberIds) {
        Project project = projects.requireForUpdate(projectId);
        access.requireWorkIn(project, "Only members of this project can add channels.");
        access.require(project, ProjectPermission.MANAGE_CHANNELS, "You can’t add channels in this project.");
        String name = Text.trim(rawName);
        String description = Text.trim(rawDescription);
        List<String> existingNames = channels.findByProjectIdOrderByCreatedAtAsc(projectId).stream()
                .map(Channel::getName).toList();
        FieldErrors errors = ChannelValidator.validate(name, description, existingNames);
        Set<String> members = new LinkedHashSet<>();
        if (isPrivate) {
            members.add(currentUser.id());
            members.addAll(validMembers(project, memberIds, Set.of(), errors));
        }
        errors.throwIfAny();

        String id = Ids.newId("c");
        Channel channel = channels.save(isPrivate
                ? Channel.privateChannel(id, projectId, name, description, currentUser.id(), time.now(), members)
                : new Channel(id, projectId, name, description, currentUser.id(), time.now()));
        setReadMarker(Conversation.channel(channel.getId()), channel.getCreatedAt());
        if (!isPrivate) {
            activity.record(projectId, "created", "created the channel", "#" + channel.getName(), null);
        } else {
            // Who may read a private channel is a membership: audited like project membership.
            audit.projectEvent("channel.private_created", projectId, "Created private channel #" + channel.getName()
                    + " in " + project.getName() + " for " + names(members));
        }
        ChannelResponse saved = ChannelResponse.from(channel);
        live.channelCreated(saved);
        return saved;
    }

    /**
     * Every new project gets its project group, in the transaction that creates the project (if this
     * fails, the project isn't created either). It is a public channel, so the people who can read
     * and post in it are the project's members, now and whenever they change; nobody else is added.
     * DevFlow Bot posts one "Project created" message in it. A project that already has its group
     * keeps it (and the database allows only one per project).
     */
    @EventListener
    void onProjectCreated(ProjectService.ProjectCreated created) {
        Project project = created.project();
        if (channels.existsByProjectIdAndProjectGroupTrue(project.getId())) {
            return;
        }
        Instant now = time.now();
        Channel group = channels.save(Channel.projectGroup(Ids.newId("c"), project.getId(), PROJECT_GROUP_NAME,
                PROJECT_GROUP_DESCRIPTION, currentUser.id(), now));
        setReadMarker(Conversation.channel(group.getId()), now);
        Message welcome = messages.save(Message.system(Ids.newId("m"), project.getId(),
                Conversation.channel(group.getId()), currentUser.id(), projectCreatedMessage(project), now));
        audit.projectEvent("channel.project_group_created", project.getId(), "Created the project group of "
                + project.getName() + " for its " + memberCount(project));

        ChannelResponse saved = ChannelResponse.from(group);
        live.channelCreated(saved);
        live.messagePosted(MessageResponse.from(welcome), saved);
    }

    /**
     * A DevFlow Bot message in the project's group about something the signed-in user did ("Daniel
     * started a call"), optionally offering a link as a button. Sent live to everyone who can read
     * the group. Nothing is posted if the project has no group.
     */
    @Transactional
    public void postToProjectGroup(String projectId, String body, String linkUrl) {
        channels.findFirstByProjectIdAndProjectGroupTrue(projectId).ifPresent(group -> {
            Message message = messages.save(Message.system(Ids.newId("m"), projectId,
                    Conversation.channel(group.getId()), currentUser.id(), Text.truncate(body, MESSAGE_MAX), linkUrl,
                    time.now()));
            live.messagePosted(MessageResponse.from(message), ChannelResponse.from(group));
        });
    }

    /** DevFlow Bot's "Project created" message: who created the project and how many people are on it. */
    private String projectCreatedMessage(Project project) {
        User creator = users.findById(currentUser.id()).orElse(null);
        String createdBy = creator == null ? "Someone"
                : creator.getName() + " (" + roleLabel(creator.getRole().value()) + ")";
        return "Project created\n"
                + "Project: " + project.getName() + "\n"
                + "Created by: " + createdBy + "\n"
                // Saved as the count at creation; Team Chat shows the current number in its place, live.
                + "Members: " + project.getMemberIds().size() + "\n\n"
                + "Welcome to the " + project.getName() + " project group.\n"
                + "Use this channel for project announcements, collaboration, and project-related discussions.";
    }

    /** "manager" -> "Manager", as the workspace role is shown in Team & roles. */
    private static String roleLabel(String role) {
        return role.isEmpty() ? role : Character.toUpperCase(role.charAt(0)) + role.substring(1);
    }

    private static String memberCount(Project project) {
        int count = project.getMemberIds().size();
        return count + (count == 1 ? " member" : " members");
    }

    /**
     * Changes who is in a private channel (its members do; anyone can leave by leaving themselves
     * out). Everyone added must be on the project, and someone has to stay.
     */
    @Transactional
    public ChannelResponse updateChannelMembers(String channelId, List<String> memberIds) {
        ConversationInfo info = find(Conversation.channel(channelId));
        Channel channel = info.channel();
        Project project = projects.require(info.projectId());
        access.requireWorkIn(project, "Only members of this project can change who is in a channel.");
        if (!channel.isPrivate()) {
            throw ValidationException.of("memberIds", "Public channels are open to everyone on the project.");
        }
        FieldErrors errors = new FieldErrors();
        Set<String> members = validMembers(project, memberIds, channel.getMemberIds(), errors);
        Set<String> withoutMe = new LinkedHashSet<>(channel.getMemberIds());
        withoutMe.remove(currentUser.id());
        boolean onlyLeaving = members.equals(withoutMe) && !members.isEmpty();
        // Anyone in the channel may leave it (not a permission, so no restriction stops it); changing who
        // else is in it needs chat.manage_channels.
        if (!onlyLeaving) {
            access.require(project, ProjectPermission.MANAGE_CHANNELS,
                    "You can’t change who is in channels in this project.");
        }
        if (errors.isEmpty() && members.isEmpty()) {
            errors.add("memberIds", "A private channel needs at least one member.");
        }
        errors.throwIfAny();

        Set<String> removed = new LinkedHashSet<>(channel.getMemberIds());
        removed.removeAll(members);
        Set<String> added = new LinkedHashSet<>(members);
        added.removeAll(channel.getMemberIds());
        if (!added.isEmpty() || !removed.isEmpty()) {
            String change = onlyLeaving ? names(Set.of(currentUser.id())) + " left"
                    : (added.isEmpty() ? "" : "added " + names(added)) + (added.isEmpty() || removed.isEmpty() ? "" : "; ")
                            + (removed.isEmpty() ? "" : "removed " + names(removed));
            audit.projectEvent("channel.members_changed", project.getId(), "Private channel #" + channel.getName()
                    + " in " + project.getName() + ": " + change);
        }
        channel.setMemberIds(members);
        ChannelResponse saved = ChannelResponse.from(channel);
        live.channelMembersChanged(saved, removed);
        return saved;
    }

    /** "Alex Rivera, Priya Natarajan", in the given order. */
    private String names(Set<String> userIds) {
        Map<String, User> byId = users.findAllByIdAsMap(List.copyOf(userIds));
        return userIds.stream().map(id -> byId.containsKey(id) ? byId.get(id).getName() : id)
                .collect(Collectors.joining(", "));
    }

    /**
     * The chosen people, if each is on the project (and not removed); an error on memberIds otherwise.
     * Deactivated accounts can't be added ({@code already}: who is in the channel now, who may stay).
     */
    private Set<String> validMembers(Project project, List<String> memberIds, Set<String> already, FieldErrors errors) {
        Set<String> chosen = new LinkedHashSet<>(memberIds == null ? List.of() : memberIds);
        Map<String, User> accounts = users.findAllByIdAsMap(List.copyOf(chosen));
        boolean allOnProject = chosen.stream().allMatch(id -> project.getMemberIds().contains(id)
                && accounts.containsKey(id) && !accounts.get(id).isRemoved());
        if (!allOnProject) {
            errors.add("memberIds", "Choose people on this project.");
        } else {
            chosen.stream().filter(id -> !already.contains(id) && !accounts.get(id).isActive()).findFirst()
                    .ifPresent(id -> errors.add("memberIds", accounts.get(id).getName()
                            + "’s account is deactivated, so they can’t be added."));
        }
        return chosen;
    }

    /**
     * The conversation, if the signed-in user may see it (404 / 403 otherwise). A private channel
     * you're not in answers 404, as if it didn't exist.
     */
    private ConversationInfo find(Conversation conversation) {
        if (Conversation.CHANNEL.equals(conversation.type())) {
            Channel channel = channels.findById(conversation.id())
                    .orElseThrow(() -> new NotFoundException("This channel no longer exists."));
            projects.requireVisible(channel.getProjectId(), ProjectPermission.VIEW_CHAT);
            if (!channel.isOpenTo(currentUser.id())) {
                throw new NotFoundException("This channel no longer exists.");
            }
            return new ConversationInfo(conversation, channel.getProjectId(), "#" + channel.getName(), null, channel);
        }
        Task task = tasks.requireVisible(conversation.id());
        projects.requireVisible(task.getProjectId(), ProjectPermission.VIEW_CHAT);
        if (TaskMeta.BUG.equals(task.getType())) {
            projects.requireVisible(task.getProjectId(), ProjectPermission.VIEW_BUGS); // a bug's discussion is the bug's
        }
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
