/*
 * Display metadata for bugs (Issues & Bugs). The API sends the keys; the same
 * keys and rules live in BugMeta.java and BugWorkflow.java.
 */

/** Workflow order: OPEN → TRIAGED → IN PROGRESS → READY FOR QA → QA TESTING → VERIFIED → CLOSED. */
export const BUG_STATUSES = [
  { key: 'open', label: 'Open', tone: 'neutral' },
  { key: 'triaged', label: 'Triaged', tone: 'violet' },
  { key: 'in_progress', label: 'In progress', tone: 'blue' },
  { key: 'ready_for_qa', label: 'Ready for QA', tone: 'amber' },
  { key: 'qa_testing', label: 'QA testing', tone: 'orange' },
  { key: 'verified', label: 'Verified', tone: 'teal' },
  { key: 'closed', label: 'Closed', tone: 'neutral' },
]

export const BUG_SEVERITIES = [
  { key: 'critical', label: 'Critical', tone: 'red', description: 'Data loss, security or the product is unusable' },
  { key: 'major', label: 'Major', tone: 'orange', description: 'A main feature is broken, with no workaround' },
  { key: 'minor', label: 'Minor', tone: 'amber', description: 'Something is wrong but there is a workaround' },
  { key: 'trivial', label: 'Trivial', tone: 'neutral', description: 'Cosmetic, such as a typo or alignment' },
]

export const BUG_ENVIRONMENTS = [
  { key: 'production', label: 'Production' },
  { key: 'staging', label: 'Staging' },
  { key: 'development', label: 'Development' },
  { key: 'local', label: 'Local' },
]

export const BUG_SORTS = [
  { key: 'newest', label: 'Newest first' },
  { key: 'oldest', label: 'Oldest first' },
  { key: 'severity', label: 'Most severe first' },
  { key: 'updated', label: 'Recently updated' },
]

/**
 * The workflow steps, in order. `note` says whether the step asks for a note
 * (required: the API refuses the step without one). `primary` marks the step
 * that moves the bug forward, shown as the main button.
 */
export const BUG_ACTIONS = [
  {
    key: 'triage',
    label: 'Triage',
    icon: 'flag',
    primary: true,
    note: 'optional',
    title: 'Triage this bug',
    description: 'Confirms the bug, its severity and priority, so work can start.',
  },
  {
    key: 'start',
    label: 'Start work',
    icon: 'play',
    primary: true,
    note: 'none',
    title: 'Start work',
    description: 'Moves the bug to In progress.',
  },
  {
    key: 'submit_for_qa',
    label: 'Send to QA',
    icon: 'send',
    primary: true,
    note: 'required',
    noteLabel: 'What was fixed',
    title: 'Send the fix to QA',
    description: 'QA will test the fix. Someone other than the assignee has to verify it.',
  },
  {
    key: 'start_qa',
    label: 'Start testing',
    icon: 'qa',
    primary: true,
    note: 'none',
    title: 'Start QA testing',
    description: 'You become the tester of this fix.',
  },
  {
    key: 'pass_qa',
    label: 'Verify fix',
    icon: 'check-circle',
    primary: true,
    note: 'required',
    noteLabel: 'How you verified it',
    title: 'Verify the fix',
    description: 'Marks the fix as verified. A manager, an admin or the reporter can then close the bug.',
  },
  {
    key: 'fail_qa',
    label: 'Fail QA',
    icon: 'x-circle',
    danger: true,
    note: 'required',
    noteLabel: 'What still fails',
    title: 'Fail QA',
    description: 'Sends the bug back to In progress for another fix.',
  },
  {
    key: 'close',
    label: 'Close bug',
    icon: 'check',
    primary: true,
    note: 'optional',
    title: 'Close this bug',
    description: 'Closed bugs can’t be edited. They can be reopened for 90 days.',
  },
  {
    key: 'reopen',
    label: 'Reopen',
    icon: 'refresh',
    note: 'required',
    noteLabel: 'Why the bug is back',
    title: 'Reopen this bug',
    description: 'Moves the bug back to Open, to be triaged again.',
  },
]

const UNKNOWN = { label: 'Unknown', tone: 'neutral' }

function findByKey(list, key) {
  return list.find((item) => item.key === key) ?? { ...UNKNOWN, key }
}

export const getBugStatusMeta = (key) => findByKey(BUG_STATUSES, key)
export const getSeverityMeta = (key) => findByKey(BUG_SEVERITIES, key)
export const getEnvironmentMeta = (key) => findByKey(BUG_ENVIRONMENTS, key)
export const getBugActionMeta = (key) => findByKey(BUG_ACTIONS, key)
