package com.devflow.user;

import com.devflow.common.CurrentUser;
import com.devflow.common.NotFoundException;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class UserController {

    private final UserRepository users;
    private final CurrentUser currentUser;

    public UserController(UserRepository users, CurrentUser currentUser) {
        this.users = users;
        this.currentUser = currentUser;
    }

    /** The signed-in user (workspaceService.fetchCurrentUser). */
    @GetMapping("/me")
    public UserResponse me() {
        return users.findById(currentUser.id())
                .map(UserResponse::from)
                .orElseThrow(() -> new NotFoundException("Your user account was not found."));
    }

    /** Everyone in the workspace, by name (workspaceService.fetchUsers). */
    @GetMapping("/users")
    public List<UserResponse> list() {
        return users.findAllByOrderByNameAsc().stream().map(UserResponse::from).toList();
    }
}
