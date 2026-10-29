package com.devflow.user;

import java.util.List;

/**
 * One page of GET /api/admin/users, plus how many accounts each tab has
 * (with the same search and role filter), for the tab counts.
 */
public record AccountPage(List<AccountResponse> items, int page, int size, long totalItems, int totalPages,
        AccountCounts counts) {
}
