package com.devflow.auth;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The role permission matrix (Team & roles, Permissions). See PermissionMatrixService. */
@RestController
@RequestMapping("/api/admin/permissions")
public class PermissionMatrixController {

    private final PermissionMatrixService matrix;

    public PermissionMatrixController(PermissionMatrixService matrix) {
        this.matrix = matrix;
    }

    @GetMapping
    public PermissionMatrixService.MatrixResponse get() {
        return matrix.get();
    }

    @PutMapping
    public PermissionMatrixService.MatrixResponse update(@RequestBody PermissionMatrixService.Matrix body) {
        return matrix.update(body);
    }
}
