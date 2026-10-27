/*
 * Validation rules for the project form. Pure functions; mirrored by the
 * backend later. Returns { fieldName: message }; empty means valid.
 */

export const PROJECT_NAME_MIN = 3
export const PROJECT_NAME_MAX = 60
export const PROJECT_DESCRIPTION_MAX = 200
export const PROJECT_KEY_PATTERN = /^[A-Z]{2,5}$/

/* All of these keep white text above 4.5:1 contrast (checked for the project badge). */
export const PROJECT_COLORS = [
  { value: '#0070b8', label: 'Blue' },
  { value: '#00706a', label: 'Teal' },
  { value: '#6e4bd8', label: 'Violet' },
  { value: '#b54708', label: 'Orange' },
  { value: '#c11574', label: 'Pink' },
  { value: '#344054', label: 'Slate' },
]

/** "Field Service App" -> "FSA", "Billing" -> "BIL". Max 4 letters, A–Z only. */
export function suggestProjectKey(name) {
  const words = name
    .toUpperCase()
    .replace(/[^A-Z\s]/g, ' ')
    .split(/\s+/)
    .filter(Boolean)

  if (words.length === 0) return ''
  if (words.length === 1) return words[0].slice(0, 3)
  return words
    .map((word) => word[0])
    .join('')
    .slice(0, 4)
}

/**
 * @param {Object} values
 * @param {Object} context
 * @param {Array}  context.existingProjects
 * @param {string|null} context.editingProjectId  Set when editing (the key is then locked).
 */
export function validateProjectForm(values, { existingProjects, editingProjectId = null }) {
  const errors = {}
  const name = values.name.trim()
  const others = existingProjects.filter((project) => project.id !== editingProjectId)

  if (!name) {
    errors.name = 'Enter a project name.'
  } else if (name.length < PROJECT_NAME_MIN) {
    errors.name = `Use at least ${PROJECT_NAME_MIN} characters.`
  } else if (name.length > PROJECT_NAME_MAX) {
    errors.name = `Keep the name under ${PROJECT_NAME_MAX} characters.`
  } else if (others.some((project) => project.name.toLowerCase() === name.toLowerCase())) {
    errors.name = 'Another project already uses this name.'
  }

  if (!editingProjectId) {
    if (!values.key) {
      errors.key = 'Enter a key.'
    } else if (!PROJECT_KEY_PATTERN.test(values.key)) {
      errors.key = 'Use 2 to 5 capital letters, like WEB or PAY.'
    } else if (others.some((project) => project.key === values.key)) {
      errors.key = `${values.key} is already used by another project.`
    }
  }

  if (values.description.trim().length > PROJECT_DESCRIPTION_MAX) {
    errors.description = `Keep the description under ${PROJECT_DESCRIPTION_MAX} characters.`
  }

  if (!PROJECT_COLORS.some((color) => color.value === values.color)) {
    errors.color = 'Choose a color.'
  }

  if (values.memberIds.length === 0) {
    errors.memberIds = 'Add at least one team member.'
  }

  return errors
}

export function toProjectPayload(values) {
  return {
    name: values.name.trim(),
    key: values.key,
    description: values.description.trim(),
    color: values.color,
    memberIds: [...values.memberIds],
  }
}
