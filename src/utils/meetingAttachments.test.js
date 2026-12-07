import { describe, expect, it } from 'vitest'
import {
  MEETING_FILE_ACCEPT,
  checkMeetingFile,
  describeFile,
  fileKind,
  filterAttachments,
  groupByDay,
  kindOptions,
  planUpload,
  uploadError,
} from './meetingAttachments.js'

const MB = 1024 * 1024
const file = (name, size = 2048) => ({ name, size })

describe('checkMeetingFile', () => {
  it('accepts the shared evidence types and Office files', () => {
    for (const name of ['shot.png', 'spec.pdf', 'demo.mp4', 'run.log', 'plan.docx', 'report.xlsx', 'deck.pptx', 'data.csv']) {
      expect(checkMeetingFile(file(name))).toBe('')
    }
    expect(MEETING_FILE_ACCEPT).toContain('.xlsx')
    expect(MEETING_FILE_ACCEPT).not.toContain('.svg')
  })

  it('refuses other types, macro-enabled Office files and SVG', () => {
    for (const name of ['run.exe', 'budget.xlsm', 'letter.docm', 'logo.svg', 'README']) {
      expect(checkMeetingFile(file(name))).toContain('can’t be attached')
    }
  })

  it('checks the name and size as the API does', () => {
    expect(checkMeetingFile(file('empty.txt', 0))).toBe('empty.txt is empty.')
    expect(checkMeetingFile(file('big.pdf', 12 * MB))).toBe('big.pdf is 12 MB. Files can be up to 10 MB.')
    expect(checkMeetingFile(file('ok.pdf', 10 * MB))).toBe('')
    expect(checkMeetingFile(file('edge.pdf', 10 * MB + 1))).toBe('edge.pdf is over 10 MB. Files can be up to 10 MB.')
    expect(checkMeetingFile(file('.PNG'))).toBe('Give the file a name before attaching it.')
    expect(checkMeetingFile(file('.png'))).toBe('Give the file a name before attaching it.')
    expect(checkMeetingFile(file(`${'x'.repeat(252)}.png`))).toContain('Rename the file')
    expect(checkMeetingFile(file('C:\\fakepath\\shot.PNG'))).toBe('')
  })
})

describe('planUpload', () => {
  it('queues the good files and explains the others', () => {
    const { accepted, problems } = planUpload([file('a.png'), file('b.exe'), file('c.pdf', 0)])
    expect(accepted.map((f) => f.name)).toEqual(['a.png'])
    expect(problems).toHaveLength(2)
  })

  it('takes a file with the same name and size as one already there (or queued) as the same file', () => {
    const existing = [{ name: 'spec.pdf', size: 2048 }]
    const queued = [file('a.png')]
    const { accepted, problems } = planUpload([file('spec.pdf'), file('a.png'), file('spec.pdf', 99), file('d.png'), file('d.png')], existing, queued)
    expect(accepted.map((f) => `${f.name}:${f.size}`)).toEqual(['spec.pdf:99', 'd.png:2048'])
    expect(problems).toEqual([
      'spec.pdf is already attached to this meeting.',
      'a.png is already attached to this meeting.',
      'd.png is already attached to this meeting.',
    ])
  })

  it('uses the API’s limits when it gives them', () => {
    expect(planUpload([file('a.png'), file('b.png'), file('c.png')], [], [], { maxPerUpload: 2 }).problems).toEqual([
      'Attach up to 2 files at a time.',
    ])
    expect(planUpload([file('a.png'), file('b.png')], [], [], { maxPerMeeting: 1 }).accepted).toHaveLength(1)
  })

  it('keeps to six at a time and twenty per meeting', () => {
    expect(planUpload(Array.from({ length: 7 }, (_, i) => file(`${i}.png`))).problems).toEqual([
      'Attach up to 6 files at a time.',
    ])
    const existing = Array.from({ length: 18 }, (_, i) => ({ name: `e${i}.txt`, size: i + 1 }))
    const { accepted, problems } = planUpload([file('a.png'), file('b.png'), file('c.png')], existing, [file('q.png')])
    expect(accepted.map((f) => f.name)).toEqual(['a.png'])
    expect(problems).toEqual([
      'A meeting can have up to 20 files, so b.png wasn’t added.',
      'A meeting can have up to 20 files, so c.png wasn’t added.',
    ])
  })
})

describe('listing', () => {
  const attachments = [
    { id: '1', name: 'Checkout.PNG', extension: 'png', size: 1536, createdAt: '2026-12-07T02:00:00Z' },
    { id: '2', name: 'Sprint report.xlsx', extension: 'xlsx', size: 3 * MB, createdAt: '2026-12-07T05:00:00Z' },
    { id: '3', name: 'spec.pdf', extension: 'pdf', size: 900, createdAt: '2026-12-01T05:00:00Z' },
  ]

  it('knows each kind', () => {
    expect(fileKind('a.jpeg')).toBe('image')
    expect(fileKind('pdf')).toBe('pdf')
    expect(fileKind('notes.csv')).toBe('spreadsheet')
    expect(fileKind('deck.pptx')).toBe('presentation')
    expect(fileKind('unknown.zzz')).toBe('text')
    expect(describeFile(attachments[1])).toBe('XLSX · 3.0 MB')
    expect(describeFile(attachments[2])).toBe('PDF · 900 B')
  })

  it('searches by name and filters by kind', () => {
    expect(filterAttachments(attachments, { query: ' checkout ' }).map((a) => a.id)).toEqual(['1'])
    expect(filterAttachments(attachments, { kind: 'pdf' }).map((a) => a.id)).toEqual(['3'])
    expect(filterAttachments(attachments, { query: 'report', kind: 'image' })).toEqual([])
    expect(kindOptions(attachments)).toEqual([
      { value: 'image', label: 'Image' },
      { value: 'pdf', label: 'PDF' },
      { value: 'spreadsheet', label: 'Spreadsheet' },
    ])
  })

  it('groups by the day they were attached, newest first', () => {
    const groups = groupByDay(attachments, new Date('2026-12-07T12:00:00'))
    expect(groups.map((g) => g.items.map((a) => a.id))).toEqual([['2', '1'], ['3']])
    expect(groups[0].label).toBe('Today')
  })
})

describe('uploadError', () => {
  it('prefers the file’s own problem', () => {
    expect(uploadError({ errors: { 'files.0': 'a.png isn’t a real .png file.' }, message: 'Invalid' })).toBe(
      'a.png isn’t a real .png file.',
    )
    expect(uploadError({ errors: { files: 'A meeting can have up to 20 files.' } })).toBe('A meeting can have up to 20 files.')
    expect(uploadError({ message: 'You aren’t invited.' })).toBe('You aren’t invited.')
    expect(uploadError(null)).toBe('The file couldn’t be attached.')
  })
})
