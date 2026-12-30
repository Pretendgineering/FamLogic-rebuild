import type { CalendarAttendance } from '../api/client';

/** What the organiser has noted for one person at one date, or empty when nothing is noted. */
export function markFor(list: CalendarAttendance[], member: string, occurrence: string): CalendarAttendance['status'] | '' {
  return list.find((a) => a.member === member && a.occurrence === occurrence)?.status ?? '';
}

export const statusLabel: Record<CalendarAttendance['status'], string> = { came: 'Came', did_not_come: 'Did not come' };

/** The line under the heading: attendance is private to the people who may edit the event. */
export const attendanceNote = 'Only you and others who can edit this event see these notes. Nobody is told, and nobody\'s answer changes.';
