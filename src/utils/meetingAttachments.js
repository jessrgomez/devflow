/*
 * Meeting attachments (MeetingAttachments.vue). Pure functions. The API applies the same rules
 * (MeetingAttachmentRules.java) and also checks each file's bytes match its type; these only spare a
 * round trip and explain what's wrong before anything is sent.
 *
 * Attachment shape (GET /api/meetings/{id}/attachments → { canUpload, maxPerMeeting, attachments }):
 *   id, meetingId, name, extension, contentType, size, uploadedById, createdAt (ISO),
 *   url (shows it), downloadUrl (saves it), preview ('image' | 'pdf' | null), canDelete
 */
import { formatDayLabel, localDayKey } from '@/utils/dates.js'
import { fileExtension, formatFileSize } from '@/utils/evidence.js'
import { EVIDENCE_EXTENSIONS } from '@/utils/testResultValidation.js'

export const MEETING_FILE_MAX_MB = 10
export const MEETING_FILE_MAX_BYTES = MEETING_FILE_MAX_MB * 1024 * 1024
export const MEETING_FILES_PER_UPLOAD = 6
export const MEETING_FILES_MAX = 20
export const MEETING_FILE_NAME_MAX = 255

/** QA evidence's types, and for meetings Word, Excel, PowerPoint and CSV (never macro-enabled ones, nor SVG). */
export const MEETING_FILE_EXTENSIONS = [...EVIDENCE_EXTENSIONS, 'docx', 'xlsx', 'pptx', 'csv']
export const MEETING_FILE_ACCEPT = MEETING_FILE_EXTENSIONS.map((extension) => `.${extension}`).join(',')

/** What the drop area says can be attached, with the API's own limits. */
export function meetingFileHint(maxFileMb = MEETING_FILE_MAX_MB, maxPerUpload = MEETING_FILES_PER_UPLOAD) {
  return `Images, PDFs, videos, text files, Word, Excel and PowerPoint, up to ${maxFileMb} MB each, ${maxPerUpload} at a time.`
}

/** The kinds shown in the list (and its type filter), each with a label and an icon. */
export const FILE_KINDS = {
  image: { label: 'Image', icon: 'file' },
  pdf: { label: 'PDF', icon: 'file' },
  document: { label: 'Document', icon: 'file' },
  spreadsheet: { label: 'Spreadsheet', icon: 'file' },
  presentation: { label: 'Presentation', icon: 'file' },
  video: { label: 'Video', icon: 'play' },
  text: { label: 'Text or log', icon: 'file' },
}

const KIND_OF = {
  png: 'image', jpg: 'image', jpeg: 'image', gif: 'image', webp: 'image',
  pdf: 'pdf',
  docx: 'document',
  xlsx: 'spreadsheet', csv: 'spreadsheet',
  pptx: 'presentation',
  mp4: 'video', webm: 'video', mov: 'video',
  txt: 'text', log: 'text', json: 'text', har: 'text',
}

/** 'image', 'pdf', 'document'... for a file name or an extension ('text' for anything unknown). */
export function fileKind(nameOrExtension) {
  const value = String(nameOrExtension ?? '')
  const extension = value.includes('.') ? fileExtension(value) : value.toLowerCase()
  return KIND_OF[extension] ?? 'text'
}

/** "PDF · 1.2 MB" */
export function describeFile(attachment) {
  const extension = (attachment.extension || fileExtension(attachment.name)).toUpperCase()
  return `${extension} · ${formatFileSize(attachment.size)}`
}

/** The name a browser gives: without any folder (the API does the same). */
function baseName(name) {
  return String(name ?? '').split(/[\\/]/).pop().trim()
}

/** Why this file can't be attached ('' if it can): its name, type and size, as the API checks them. */
export function checkMeetingFile(file) {
  const name = baseName(file.name)
  const extension = fileExtension(name)
  if (!name || name.toLowerCase() === `.${extension}`) return 'Give the file a name before attaching it.'
  if (!MEETING_FILE_EXTENSIONS.includes(extension)) {
    return `${name} can’t be attached. Use an image, video, PDF, text file, or a Word, Excel or PowerPoint file.`
  }
  if (name.length > MEETING_FILE_NAME_MAX) {
    return `Rename the file to under ${MEETING_FILE_NAME_MAX} characters before attaching it.`
  }
  if (file.size <= 0) return `${name} is empty.`
  if (file.size > MEETING_FILE_MAX_BYTES) {
    const shown = formatFileSize(file.size)
    // Just over the limit rounds to "10 MB": say "over" rather than contradict the limit (as the API does).
    const size = shown === `${MEETING_FILE_MAX_MB} MB` ? `over ${shown}` : shown
    return `${name} is ${size}. Files can be up to ${MEETING_FILE_MAX_MB} MB.`
  }
  return ''
}

/**
 * Which of the chosen files go into the upload queue, and why the others don't: { accepted, problems }.
 * `existing` are the meeting's files and `queued` the files in the upload queue (waiting, uploading or
 * failed and not dismissed: all count towards the 20, and a file with the same name and size as one of
 * them is taken as the same file). The limits are the API's.
 */
export function planUpload(
  files,
  existing = [],
  queued = [],
  { maxPerMeeting = MEETING_FILES_MAX, maxPerUpload = MEETING_FILES_PER_UPLOAD } = {},
) {
  const accepted = []
  const problems = []
  const same = (a, b) => baseName(a.name) === baseName(b.name) && a.size === b.size
  if (files.length > maxPerUpload) {
    return { accepted, problems: [`Attach up to ${maxPerUpload} files at a time.`] }
  }
  let room = maxPerMeeting - existing.length - queued.length
  for (const file of files) {
    const problem = checkMeetingFile(file)
    if (problem) {
      problems.push(problem)
    } else if ([...existing, ...queued, ...accepted].some((other) => same(file, other))) {
      problems.push(`${baseName(file.name)} is already attached to this meeting.`)
    } else if (room <= 0) {
      problems.push(`A meeting can have up to ${maxPerMeeting} files, so ${baseName(file.name)} wasn’t added.`)
    } else {
      accepted.push(file)
      room -= 1
    }
  }
  return { accepted, problems }
}

/** The files whose name has `query` in it (any case), of one kind ('' for all). */
export function filterAttachments(attachments, { query = '', kind = '' } = {}) {
  const words = query.trim().toLowerCase()
  return attachments.filter(
    (attachment) =>
      (!words || attachment.name.toLowerCase().includes(words)) && (!kind || fileKind(attachment.name) === kind),
  )
}

/** The kinds present, for the type filter, in FILE_KINDS order: [{ value, label }]. */
export function kindOptions(attachments) {
  const present = new Set(attachments.map((attachment) => fileKind(attachment.name)))
  return Object.entries(FILE_KINDS)
    .filter(([kind]) => present.has(kind))
    .map(([value, meta]) => ({ value, label: meta.label }))
}

/** Grouped by the local day they were attached, newest day first: [{ key, label, items }]. */
export function groupByDay(attachments, now = new Date()) {
  const groups = new Map()
  for (const attachment of [...attachments].sort((a, b) => b.createdAt.localeCompare(a.createdAt))) {
    const key = localDayKey(attachment.createdAt)
    if (!groups.has(key)) groups.set(key, { key, label: formatDayLabel(key, now), items: [] })
    groups.get(key).items.push(attachment)
  }
  return [...groups.values()]
}

/** The API's message for a failed upload: the file's own problem first. */
export function uploadError(err) {
  const errors = err?.errors ?? {}
  return errors['files.0'] ?? errors.files ?? Object.values(errors)[0] ?? err?.message ?? 'The file couldn’t be attached.'
}
