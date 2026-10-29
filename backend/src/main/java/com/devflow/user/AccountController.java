package com.devflow.user;

import com.devflow.common.PatchBody;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Managing people (admins only; the list itself is GET /api/users). */
@RestController
@RequestMapping("/api/admin/users")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse create(@RequestBody AccountRequests.Create request) {
        return accounts.create(request);
    }

    /** { role?, active? } */
    @PatchMapping("/{userId}")
    public UserResponse update(@PathVariable String userId, @RequestBody Map<String, Object> changes) {
        return accounts.update(userId, new PatchBody(changes));
    }

    @PutMapping("/{userId}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@PathVariable String userId, @RequestBody AccountRequests.PasswordReset request) {
        accounts.resetPassword(userId, request);
    }
}
