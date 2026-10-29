package com.devflow.user;

/** How many accounts are active, deactivated and removed (the Team page's tab counts). */
public record AccountCounts(long active, long deactivated, long removed) {
}
