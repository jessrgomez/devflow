package com.devflow.integration;

import com.devflow.common.DevflowProperties;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.UnauthorizedException;
import com.devflow.live.LiveUpdates;
import com.devflow.task.Task;
import com.devflow.task.TaskRepository;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * GitHub webhook deliveries (POST /api/integrations/github). Commits and pull
 * requests whose message, title, description or branch mention a task key
 * (WEB-142, or web-142 in a branch name) are linked to those tasks.
 *
 * Only deliveries signed with DEVFLOW_GITHUB_WEBHOOK_SECRET are accepted
 * (X-Hub-Signature-256: an HMAC-SHA256 of the exact request body). Without a
 * secret the endpoint doesn't exist (404).
 */
@Service
public class GitHubWebhookService {

    /** A project key (2 to 5 letters) and a number, not inside a longer word or number. */
    static final Pattern TASK_KEY = Pattern.compile("(?<![A-Za-z0-9])([A-Za-z]{2,5}-[1-9][0-9]{0,8})(?![A-Za-z0-9])");
    private static final int MAX_KEYS_PER_ITEM = 10;
    private static final int TITLE_MAX = 300;
    private static final int AUTHOR_MAX = 100;
    private static final Set<String> PULL_REQUEST_ACTIONS = Set.of("opened", "edited", "reopened", "closed",
            "synchronize", "ready_for_review");

    /** What a delivery did: { event, linked } (how many task links were added or updated). */
    public record Result(String event, int linked) {
    }

    private final DevflowProperties properties;
    private final GitLinkRepository links;
    private final TaskRepository tasks;
    private final JsonMapper json;
    private final TimeSource time;
    private final LiveUpdates live;

    public GitHubWebhookService(DevflowProperties properties, GitLinkRepository links, TaskRepository tasks,
            JsonMapper json, TimeSource time, LiveUpdates live) {
        this.properties = properties;
        this.links = links;
        this.tasks = tasks;
        this.json = json;
        this.time = time;
        this.live = live;
    }

    @Transactional
    public Result receive(String event, String signature, byte[] body) {
        String secret = properties.integrations().githubWebhookSecret();
        if (secret == null) {
            throw new NotFoundException("The GitHub integration isn't set up on this server.");
        }
        if (!signatureMatches(secret, body, signature)) {
            throw new UnauthorizedException("The webhook signature doesn't match. Check the secret in GitHub.");
        }
        JsonNode payload = json.readTree(body);
        String repository = Text.truncate(payload.path("repository").path("full_name").asString(""), 140);
        int linked = switch (Text.trim(event)) {
            case "push" -> linkCommits(repository, payload.path("commits"));
            case "pull_request" -> linkPullRequest(repository, payload);
            default -> 0; // "ping" when the webhook is added, and events we don't use
        };
        return new Result(event, linked);
    }

    static boolean signatureMatches(String secret, byte[] body, String header) {
        if (header == null || !header.startsWith("sha256=")) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = HexFormat.of().formatHex(mac.doFinal(body)).getBytes(StandardCharsets.US_ASCII);
            byte[] given = header.substring("sha256=".length()).toLowerCase(Locale.ROOT)
                    .getBytes(StandardCharsets.US_ASCII);
            return MessageDigest.isEqual(expected, given);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }

    /** The task keys mentioned in these texts, upper-case, in order, at most 10. */
    static Set<String> taskKeys(String... texts) {
        Set<String> keys = new LinkedHashSet<>();
        for (String text : texts) {
            Matcher matcher = TASK_KEY.matcher(text == null ? "" : text);
            while (matcher.find() && keys.size() < MAX_KEYS_PER_ITEM) {
                keys.add(matcher.group(1).toUpperCase(Locale.ROOT));
            }
        }
        return keys;
    }

    private int linkCommits(String repository, JsonNode commits) {
        int linked = 0;
        for (int i = 0; i < commits.size(); i++) {
            JsonNode commit = commits.get(i);
            String message = commit.path("message").asString("");
            String sha = commit.path("id").asString("");
            String url = commit.path("url").asString("");
            if (sha.isEmpty() || !isWebLink(url)) {
                continue;
            }
            String author = firstNonBlank(commit.path("author").path("username").asString(""),
                    commit.path("author").path("name").asString(""));
            Instant at = parseTime(commit.path("timestamp").asString(""));
            for (Task task : tasksMentioned(message)) {
                save(task, GitLink.COMMIT, repository, sha, message.lines().findFirst().orElse(""), url, author, null,
                        at);
                linked++;
            }
        }
        return linked;
    }

    private int linkPullRequest(String repository, JsonNode payload) {
        JsonNode pull = payload.path("pull_request");
        String url = pull.path("html_url").asString("");
        if (!PULL_REQUEST_ACTIONS.contains(payload.path("action").asString("")) || !isWebLink(url)) {
            return 0;
        }
        String title = pull.path("title").asString("");
        String state;
        if (pull.path("merged").asBoolean(false)) {
            state = "merged";
        } else {
            state = "closed".equals(pull.path("state").asString("")) ? "closed" : "open";
        }
        String number = String.valueOf(pull.path("number").asInt());
        String author = pull.path("user").path("login").asString("");
        Instant openedAt = parseTime(pull.path("created_at").asString(""));
        String branch = pull.path("head").path("ref").asString("");

        int linked = 0;
        for (Task task : tasksMentioned(title, pull.path("body").asString(""), branch)) {
            save(task, GitLink.PULL_REQUEST, repository, number, title, url, author, state, openedAt);
            linked++;
        }
        return linked;
    }

    private List<Task> tasksMentioned(String... texts) {
        Set<String> keys = taskKeys(texts);
        return keys.isEmpty() ? List.of() : tasks.findByKeyIn(keys);
    }

    private void save(Task task, String kind, String repository, String externalId, String title, String url,
            String author, String state, Instant happenedAt) {
        Instant now = time.now();
        GitLink link = links.findByTaskIdAndKindAndRepositoryAndExternalId(task.getId(), kind, repository, externalId)
                .orElseGet(() -> new GitLink(Ids.newId("gl"), task.getId(), task.getProjectId(), kind, repository,
                        externalId, happenedAt == null ? now : happenedAt));
        link.update(Text.truncate(Text.trim(title), TITLE_MAX), url, Text.truncate(author, AUTHOR_MAX), state, now);
        links.save(link);
        live.gitLinked(GitLinkResponse.from(link));
    }

    /** Only http(s) links are stored, since they're shown as links. */
    private static boolean isWebLink(String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        return (lower.startsWith("https://") || lower.startsWith("http://")) && url.length() <= 2048;
    }

    private static String firstNonBlank(String first, String second) {
        return first.isBlank() ? second : first;
    }

    private static Instant parseTime(String text) {
        try {
            return text.isEmpty() ? null : OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
