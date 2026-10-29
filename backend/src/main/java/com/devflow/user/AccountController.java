package com.devflow.user;

import com.devflow.common.PatchBody;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Managing people (admins only): the Team & roles page. */
@RestController
@RequestMapping("/api/admin/users")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    /** ?status=active|deactivated|removed&q=&role=&eligibleOnly=&page=0&size=20, by name. */
    @GetMapping
    public AccountPage list(@RequestParam(defaultValue = "active") String status,
            @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String role,
            @RequestParam(defaultValue = "false") boolean eligibleOnly, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return accounts.list(status, q, role, eligibleOnly, page, size);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse create(@RequestBody AccountRequests.Create request) {
        return accounts.create(request);
    }

    /** { role?, active? } */
    @PatchMapping("/{userId}")
    public AccountResponse update(@PathVariable String userId, @RequestBody Map<String, Object> changes) {
        return accounts.update(userId, new PatchBody(changes));
    }

    @PutMapping("/{userId}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@PathVariable String userId, @RequestBody AccountRequests.PasswordReset request) {
        accounts.resetPassword(userId, request);
    }

    /** Soft removal; only for accounts deactivated at least 30 days ago. */
    @DeleteMapping("/{userId}")
    public AccountResponse remove(@PathVariable String userId) {
        return accounts.remove(userId);
    }

    /** Back from Removed, as a deactivated account. */
    @PostMapping("/{userId}/restore")
    public AccountResponse restore(@PathVariable String userId) {
        return accounts.restore(userId);
    }
}
