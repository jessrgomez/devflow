package com.devflow.release;

import com.devflow.common.PatchBody;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** releaseService.js */
@RestController
@RequestMapping("/api")
public class ReleaseController {

    private final ReleaseService releases;

    public ReleaseController(ReleaseService releases) {
        this.releases = releases;
    }

    @GetMapping("/projects/{projectId}/releases")
    public List<ReleaseResponse> list(@PathVariable String projectId) {
        return releases.listForProject(projectId);
    }

    @PostMapping("/projects/{projectId}/releases")
    @ResponseStatus(HttpStatus.CREATED)
    public ReleaseResponse create(@PathVariable String projectId, @RequestBody ReleaseRequest request) {
        return releases.create(projectId, request);
    }

    @PatchMapping("/releases/{releaseId}")
    public ReleaseResponse update(@PathVariable String releaseId, @RequestBody Map<String, Object> changes) {
        return releases.update(releaseId, new PatchBody(changes));
    }

    @GetMapping("/projects/{projectId}/deployments")
    public List<DeploymentResponse> deployments(@PathVariable String projectId) {
        return releases.deploymentsForProject(projectId);
    }

    @PostMapping("/releases/{releaseId}/deployments")
    @ResponseStatus(HttpStatus.CREATED)
    public DeploymentResponse recordDeployment(@PathVariable String releaseId,
            @RequestBody DeploymentRequest request) {
        return releases.recordDeployment(releaseId, request);
    }
}
