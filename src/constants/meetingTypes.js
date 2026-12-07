/*
 * Developer & QA meeting workflows: the kinds of meeting and their own values. The API sends and
 * receives the keys; the same keys live in MeetingTypes.java, BugReviewResponses.java and
 * SprintReviewResponses.java.
 */

/** In the order the meeting form offers them. Every meeting before these types is a plain one. */
export const MEETING_TYPES = [
  { key: 'general', label: 'Meeting', plural: 'Meetings', icon: 'calendar', tone: 'neutral' },
  { key: 'standup', label: 'Daily Standup', plural: 'Daily Standups', icon: 'users', tone: 'blue' },
  { key: 'bug_review', label: 'Bug Review', plural: 'Bug Reviews', icon: 'bug', tone: 'red' },
  { key: 'sprint_review', label: 'Sprint Review', plural: 'Sprint Reviews', icon: 'sprint', tone: 'violet' },
]

export const getMeetingTypeMeta = (key) => MEETING_TYPES.find((type) => type.key === key) ?? MEETING_TYPES[0]

/** The Meetings page's views (?view=): everything, yours, or one kind. */
export const MEETING_VIEWS = [
  { key: 'all', label: 'All meetings' },
  { key: 'mine', label: 'My meetings' },
  { key: 'standup', label: 'Daily Standups' },
  { key: 'bug_review', label: 'Bug Reviews' },
  { key: 'sprint_review', label: 'Sprint Reviews' },
]

/**
 * Each kind's agenda to start a new meeting with (the organizer changes it as they like). Changing
 * the kind of an existing meeting never touches its agenda.
 */
export const AGENDA_TEMPLATES = {
  general: [],
  standup: [
    'Yesterday’s accomplishments',
    'Today’s planned work',
    'Blockers and dependencies',
    'Assistance required',
  ],
  bug_review: [
    'Review unresolved bugs',
    'Confirm severity and priority',
    'Assign responsible developers',
    'Review resolution decisions',
    'Identify follow-up actions',
  ],
  sprint_review: ['Sprint objectives', 'Completed work', 'Pending work', 'QA results', 'Blockers and risks', 'Release readiness'],
}

/** What a Bug Review concludes about a bug: review decisions, not bug statuses. */
export const BUG_REVIEW_DECISIONS = [
  { key: 'confirmed', label: 'Confirmed bug', tone: 'blue' },
  { key: 'ready_for_development', label: 'Ready for development', tone: 'teal' },
  { key: 'needs_investigation', label: 'Needs investigation', tone: 'amber' },
  { key: 'duplicate', label: 'Duplicate', tone: 'neutral' },
  { key: 'cannot_reproduce', label: 'Cannot reproduce', tone: 'neutral' },
  { key: 'expected_behavior', label: 'Expected behavior', tone: 'neutral' },
  { key: 'deferred', label: 'Deferred', tone: 'violet' },
  { key: 'rejected', label: 'Rejected', tone: 'red', needsTriage: true },
]

export const getDecisionMeta = (key) => BUG_REVIEW_DECISIONS.find((decision) => decision.key === key) ?? null

/** What applying a decision would change on the bug (BugReviewResponses.Decision#changes). */
export const DECISION_CHANGE_LABELS = {
  severity: 'severity',
  priority: 'priority',
  assignee: 'developer',
  triage: 'triage it',
}

/** A Sprint Review's release readiness results: never a release's or deployment's status. */
export const READINESS_RESULTS = [
  { key: 'ready', label: 'Ready for Release', tone: 'teal' },
  { key: 'ready_with_known_issues', label: 'Ready with Known Issues', tone: 'amber' },
  { key: 'not_ready', label: 'Not Ready', tone: 'red' },
  { key: 'pending_review', label: 'Pending Review', tone: 'neutral' },
]

export const getReadinessMeta = (key) => READINESS_RESULTS.find((result) => result.key === key) ?? null

/** The release readiness notes, in the order the form shows them (the API's field names). */
export const READINESS_NOTES = [
  { key: 'developmentNotes', label: 'Development completion' },
  { key: 'qaNotes', label: 'QA completion' },
  { key: 'bugNotes', label: 'Critical and high-priority bugs' },
  { key: 'blockerNotes', label: 'Outstanding blockers' },
  { key: 'deploymentNotes', label: 'Deployment readiness' },
]

/** Text limits, as on the server. */
export const STANDUP_TEXT_MAX = 2000
export const STANDUP_BLOCKER_MAX = 1000
export const STANDUP_TASKS_MAX = 20
export const DECISION_DISCUSSION_MAX = 2000
export const DECISION_FOLLOW_UP_MAX = 1000
export const READINESS_NOTES_MAX = 1000
export const READINESS_TEXT_MAX = 2000
