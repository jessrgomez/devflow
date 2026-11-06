package com.devflow.release;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.PatchBody;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.live.LiveUpdates;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Releases and their deployments. The project's Project Manager or Tech Lead, managers and
 * admins (releases.manage) create and edit releases and record deployments; CI can record
 * deployments too (DeploymentWebhookController).
 * A successful production deployment ships the release.
 */
@Service
public class ReleaseService {

    private static final String RELEASES_MESSAGE = "Only the project’s Project Manager or Tech Lead, managers and admins can manage releases.";
    private static final String DEPLOY_MESSAGE = "Only the project’s Tech Lead, managers and admins can record deployments.";

    private final ReleaseRepository releases;
    private final DeploymentRepository deployments;
    private final ProjectService projects;
    private final ActivityService activity;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final AccessPolicy access;
    private final LiveUpdates live;

    public ReleaseService(ReleaseRepository releases, DeploymentRepository deployments, ProjectService projects,
            ActivityService activity, CurrentUser currentUser, TimeSource time, AccessPolicy access,
            LiveUpdates live) {
        this.releases = releases;
        this.deployments = deployments;
        this.projects = projects;
        this.activity = activity;
        this.currentUser = currentUser;
        this.time = time;
        this.access = access;
        this.live = live;
    }

    /** The project's releases, newest first. */
    @Transactional(readOnly = true)
    public List<ReleaseResponse> listForProject(String projectId) {
        projects.requireVisible(projectId, ProjectPermission.VIEW_RELEASES);
        return releases.findByProjectIdOrderByCreatedAtDesc(projectId).stream().map(ReleaseResponse::from).toList();
    }

    /** The project's deployments, newest first. */
    @Transactional(readOnly = true)
    public List<DeploymentResponse> deploymentsForProject(String projectId) {
        projects.requireVisible(projectId, ProjectPermission.VIEW_RELEASES);
        return deployments.findByProjectIdOrderByDeployedAtDesc(projectId).stream()
                .map(DeploymentResponse::from)
                .toList();
    }

    /** The release, or a 404. */
    @Transactional(readOnly = true)
    public Release require(String releaseId) {
        return releases.findById(releaseId)
                .orElseThrow(() -> new NotFoundException("This release no longer exists."));
    }

    @Transactional
    public ReleaseResponse create(String projectId, ReleaseRequest request) {
        Project project = projects.requireForUpdate(projectId); // one new version at a time per project
        access.require(project, ProjectPermission.MANAGE_RELEASES, RELEASES_MESSAGE);
        ReleaseValidator.Values values = new ReleaseValidator.Values(Text.trim(request.version()),
                Text.trim(request.name()), Text.trim(request.description()), Text.trimToNull(request.targetDate()));
        ReleaseValidator.validate(values, versionsIn(project.getId(), null)).throwIfAny();

        Release release = new Release(Ids.newId("rel"), project.getId(), currentUser.id(), time.now());
        release.apply(values, release.getCreatedAt());
        releases.save(release);
        activity.record(project.getId(), "created", "created release", release.label(), null);
        return announce(release);
    }

    /** Changes any of version, name, description, targetDate. */
    @Transactional
    public ReleaseResponse update(String releaseId, PatchBody changes) {
        Release release = require(releaseId);
        access.require(projects.require(release.getProjectId()), ProjectPermission.MANAGE_RELEASES, RELEASES_MESSAGE);
        ReleaseValidator.Values values = new ReleaseValidator.Values(
                Text.trim(changes.string("version", release.getVersion())),
                Text.trim(changes.string("name", release.getName())),
                Text.trim(changes.string("description", release.getDescription())),
                Text.trimToNull(changes.string("targetDate",
                        release.getTargetDate() == null ? null : release.getTargetDate().toString())));
        ReleaseValidator.validate(values, versionsIn(release.getProjectId(), release.getId())).throwIfAny();

        release.apply(values, time.now());
        activity.record(release.getProjectId(), "updated", "updated release", release.label(), null);
        return announce(release);
    }

    /** Recorded on the Releases page by someone with releases.deploy (the Tech Lead, managers, admins). */
    @Transactional
    public DeploymentResponse recordDeployment(String releaseId, DeploymentRequest request) {
        Release release = require(releaseId);
        access.require(projects.require(release.getProjectId()), ProjectPermission.DEPLOY, DEPLOY_MESSAGE);
        return record(release, request, Deployment.SOURCE_MANUAL, currentUser.id());
    }

    /** Reported by CI for a project key (WEB) and version ("2.14.0" or "v2.14.0"). */
    @Transactional
    public DeploymentResponse recordDeploymentFromCi(String projectKey, String version, DeploymentRequest request) {
        String key = Text.trim(projectKey).toUpperCase(Locale.ROOT);
        Project project = projects.findByKey(key)
                .orElseThrow(() -> new NotFoundException("There is no project with the key " + key + "."));
        String wanted = ReleaseValidator.normalize(Text.trim(version));
        Release release = releases.findByProjectIdOrderByCreatedAtDesc(project.getId()).stream()
                .filter(candidate -> ReleaseValidator.normalize(candidate.getVersion()).equals(wanted))
                .findFirst()
                .orElseThrow(() -> new NotFoundException(key + " has no release " + Text.trim(version)
                        + ". Create it on the Releases page first."));
        return record(release, request, Deployment.SOURCE_CI, null);
    }

    private DeploymentResponse record(Release release, DeploymentRequest request, String source, String userId) {
        DeploymentValidator.Values values = DeploymentValidator.Values.of(request);
        DeploymentValidator.validate(values).throwIfAny();

        Instant now = time.now();
        Deployment deployment = deployments.save(new Deployment(Ids.newId("dep"), release, values, source, userId,
                now));
        boolean ships = deployment.shipsRelease() && !release.isReleased();
        if (ships) {
            release.markReleased(userId, now);
        }

        String action = ships ? "released" : "deployed";
        String detail = "to " + deployment.getEnvironment()
                + (Deployment.FAILED.equals(deployment.getStatus()) ? ", which failed" : "");
        if (userId == null) {
            activity.recordAutomated(release.getProjectId(), "deploy", action, release.label(), detail);
        } else {
            activity.record(release.getProjectId(), "deploy", action, release.label(), detail);
        }

        DeploymentResponse saved = DeploymentResponse.from(deployment);
        live.deploymentRecorded(saved);
        if (ships) {
            announce(release);
        }
        return saved;
    }

    /** The project's release versions, except the one being edited. */
    private List<String> versionsIn(String projectId, String exceptReleaseId) {
        return releases.findByProjectIdOrderByCreatedAtDesc(projectId).stream()
                .filter(release -> !release.getId().equals(exceptReleaseId))
                .map(Release::getVersion)
                .toList();
    }

    private ReleaseResponse announce(Release release) {
        ReleaseResponse saved = ReleaseResponse.from(release);
        live.releaseSaved(saved);
        return saved;
    }
}
