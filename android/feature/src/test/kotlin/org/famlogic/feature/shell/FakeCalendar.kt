package org.famlogic.feature.shell

import java.time.OffsetDateTime
import org.famlogic.core.api.models.Calendar
import org.famlogic.core.api.models.CalendarAudience
import org.famlogic.core.api.models.CalendarEvent
import org.famlogic.core.api.models.CalendarInvitation
import org.famlogic.core.api.models.CalendarOccurrence
import org.famlogic.core.api.models.CalendarRsvpRequest
import org.famlogic.core.api.models.CreateCalendarEventRequest
import org.famlogic.core.api.models.CreateCalendarRequest
import org.famlogic.core.api.models.EditCalendarEventRequest
import org.famlogic.core.calendar.CalendarBackend
import org.famlogic.core.session.ShellProblem

/** Made-up Cedar calendars. */
val cedarCalendars = listOf(
    Calendar("cal-1", 1, "Cedar family", Calendar.Color.blue, "", "", "", false, "m-g1", false, CalendarAudience(CalendarAudience.Kind.everyone), listOf("add_items", "edit_items")),
    Calendar("cal-2", 1, "Mira's own", Calendar.Color.purple, "", "", "", false, "m-g1", true, CalendarAudience(CalendarAudience.Kind.`private`), listOf("add_items", "edit_items")),
)

fun occurrence(
    id: String, title: String, start: String, end: String, calendar: String = "cal-1",
    allDay: Boolean = false, recurring: Boolean = false, key: String = "", location: String = "", zone: String = "UTC",
) = CalendarOccurrence(
    eventId = id, calendarId = calendar, occurrenceKey = key.ifEmpty { start.take(19) }, title = title, notes = "", location = location,
    zone = zone, start = OffsetDateTime.parse(start), end = OffsetDateTime.parse(end), allDay = allDay, recurring = recurring, moved = false,
)

val cedarOccurrences = listOf(
    occurrence("e1", "Dentist", "2026-12-23T09:00:00Z", "2026-12-23T10:00:00Z", location = "Main Street"),
    occurrence("e2", "Lake weekend", "2026-12-26T00:00:00Z", "2026-12-28T00:00:00Z", allDay = true),
    occurrence("e3", "Soccer practice", "2026-12-22T17:30:00Z", "2026-12-22T18:30:00Z", recurring = true, key = "2026-12-22T17:30:00"),
    occurrence("e4", "Ada's recital", "2026-12-23T18:00:00Z", "2026-12-23T19:30:00Z", calendar = "cal-2"),
    occurrence("e5", "Pack the car", "2026-12-26T08:00:00Z", "2026-12-26T09:00:00Z"),
)

fun calEvent(
    id: String = "e1", title: String = "Dentist", start: String = "2026-12-23T09:00:00", end: String = "2026-12-23T10:00:00",
    rule: String = "", allDay: Boolean = false, reminders: List<Int> = emptyList(),
) = CalendarEvent(
    id = id, revision = 3, uid = "uid-$id", calendarId = "cal-1", title = title, notes = "", location = "", start = start, end = end,
    zone = "UTC", allDay = allDay, rule = rule, exDates = emptyList(), rDates = emptyList(), overrides = emptyMap(), splitFrom = "",
    owner = "m-g1", `private` = false, reminders = reminders, audience = CalendarAudience(CalendarAudience.Kind.everyone),
)

/** A server for the calendar that does what the test says. */
class FakeCalendar(
    var calendars: List<Calendar> = cedarCalendars,
    var occurrences: List<CalendarOccurrence> = cedarOccurrences,
    var invitations: List<CalendarInvitation> = emptyList(),
    var event: CalendarEvent = calEvent(),
) : CalendarBackend {
    var failWith: ShellProblem? = null
    var hiddenNow: List<String> = emptyList()
    var droppedDates: List<String> = emptyList()
    val created = mutableListOf<CreateCalendarEventRequest>()
    var kinds: List<Pair<String, String>> = emptyList()
    var held: List<String> = emptyList()
    override suspend fun dayKinds(groupId: String) = kinds
    override suspend fun heldReminders(groupId: String, eventId: String) = held
    val edits = mutableListOf<EditCalendarEventRequest>()
    val deleted = mutableListOf<String>()
    val answers = mutableListOf<Pair<String, CalendarRsvpRequest.Response>>()
    val newCalendars = mutableListOf<String>()
    val windows = mutableListOf<Pair<OffsetDateTime, OffsetDateTime>>()

    private fun check() { failWith?.let { throw it } }

    override suspend fun calendars(groupId: String) = calendars.also { check() }
    override suspend fun hidden(groupId: String) = hiddenNow
    override suspend fun setHidden(groupId: String, hidden: List<String>): List<String> { check(); hiddenNow = hidden; return hidden }
    override suspend fun occurrences(groupId: String, from: OffsetDateTime, to: OffsetDateTime): List<CalendarOccurrence> {
        check(); windows += from to to
        return occurrences.filter { it.start.isBefore(to) && it.end.isAfter(from) }
    }
    override suspend fun invitations(groupId: String) = invitations
    override suspend fun answer(groupId: String, eventId: String, response: CalendarRsvpRequest.Response) {
        check(); answers += eventId to response
        invitations = invitations.filter { it.eventId != eventId }
    }
    override suspend fun event(groupId: String, eventId: String) = event.also { check() }
    var inviteList: List<org.famlogic.core.api.models.CalendarInvite> = emptyList()
    val rsvps = mutableListOf<List<Any?>>()
    val savedInvites = mutableListOf<List<Pair<String, Boolean>>>()
    override suspend fun members(groupId: String) = cedarMembers.also { check() }
    override suspend fun invites(groupId: String, eventId: String) = inviteList.also { check() }
    var rsvpDue: java.time.OffsetDateTime? = null
    var offerList = emptyList<org.famlogic.core.api.models.ChecklistTemplate>()
    val offerLog = mutableListOf<String>()
    override suspend fun offers(groupId: String, matches: List<org.famlogic.core.api.models.ChecklistTemplateLink>): List<org.famlogic.core.api.models.ChecklistTemplate> { offerLog += "ask " + matches.joinToString { "${it.kind.value}:${it.value}" }; return offerList }
    override suspend fun acceptOffer(groupId: String, templateId: String, title: String) { offerLog += "accept $templateId $title" }
    var othersOn = false
    var otherEvents = listOf(occurrence("o1", "Choir", "2026-12-23T16:00:00Z", "2026-12-23T17:00:00Z", calendar = "other:g2").copy(title = "Lake group: Choir"))
    val otherLog = mutableListOf<String>()
    override suspend fun otherGroupsOn(groupId: String) = othersOn
    override suspend fun setOtherGroupsOn(groupId: String, on: Boolean) { othersOn = on; otherLog += "set $on" }
    override suspend fun otherGroups(groupId: String, from: OffsetDateTime, to: OffsetDateTime) = listOf("Lake group") to otherEvents.filter { it.start.isBefore(to) && it.end.isAfter(from) }
    var busyList = emptyList<org.famlogic.core.api.models.CalendarMemberBusy>()
    val busyWindows = mutableListOf<Pair<OffsetDateTime, OffsetDateTime>>()
    override suspend fun availability(groupId: String, eventId: String, from: OffsetDateTime, to: OffsetDateTime): List<org.famlogic.core.api.models.CalendarMemberBusy> { busyWindows += from to to; return busyList }
    var marks = emptyList<org.famlogic.core.api.models.CalendarAttendance>()
    val attendanceLog = mutableListOf<String>()
    override suspend fun attendance(groupId: String, eventId: String) = marks
    override suspend fun setAttendance(groupId: String, eventId: String, member: String, status: org.famlogic.core.api.models.SetCalendarAttendanceRequest.Status?, occurrence: String?) {
        attendanceLog += "$member ${status?.value} $occurrence"
        marks = marks.filterNot { it.member == member && it.occurrence == occurrence.orEmpty() } + listOfNotNull(status?.let { org.famlogic.core.api.models.CalendarAttendance(member, occurrence.orEmpty(), org.famlogic.core.api.models.CalendarAttendance.Status.entries.first { x -> x.value == it.value }) })
    }
    var guestList = emptyList<org.famlogic.core.api.models.GuestLink>()
    val guestLog = mutableListOf<String>()
    override suspend fun guestLinks(groupId: String, eventId: String) = guestList
    override suspend fun makeGuestLink(groupId: String, eventId: String, request: org.famlogic.core.api.models.CreateGuestLinkRequest): org.famlogic.core.calendar.NewGuestLink {
        guestLog += "make ${request.label} days=${request.days} place=${request.showPlace} notes=${request.showNotes} extra=${request.extraMax} ask=${request.ask}"
        val at = java.time.OffsetDateTime.parse("2026-12-30T10:00:00Z")
        guestList = guestList + org.famlogic.core.api.models.GuestLink("gl${guestList.size + 1}", request.label, at, at.plusDays(request.days.toLong()), false, request.showNotes ?: false, request.showPlace ?: false, request.extraMax ?: 0, request.ask.orEmpty(), "", 0, "")
        return org.famlogic.core.calendar.NewGuestLink(request.label, "https://home.example/#/guest/gl9")
    }
    override suspend fun stopGuestLink(groupId: String, eventId: String, linkId: String) { guestLog += "stop $linkId"; guestList = guestList.filter { it.id != linkId } }
    override suspend fun noteGuestFood(groupId: String, eventId: String, guest: String, kind: org.famlogic.core.api.models.CreateDietaryTagRequest.Kind, label: String, level: org.famlogic.core.api.models.CreateDietaryTagRequest.Level) {
        guestLog += "food $guest ${kind.value} $label ${level.value}"
    }
    var jobList = emptyList<org.famlogic.core.api.models.CalendarJob>()
    val jobLog = mutableListOf<String>()
    override suspend fun jobs(groupId: String, eventId: String) = jobList
    override suspend fun addJob(groupId: String, eventId: String, title: String, occurrence: String?, assignee: String?) {
        jobLog += "add $title $occurrence $assignee"
        jobList = jobList + org.famlogic.core.api.models.CalendarJob("j${jobList.size + 1}", title, false, occurrence, assignee)
    }
    override suspend fun setJobMine(groupId: String, eventId: String, jobId: String, mine: Boolean) {
        jobLog += "mine $jobId $mine"
        jobList = jobList.map { if (it.id == jobId) it.copy(assignee = if (mine) "m-g1" else null) else it }
    }
    override suspend fun setJobDone(groupId: String, eventId: String, jobId: String, done: Boolean) {
        jobLog += "done $jobId $done"
        jobList = jobList.map { if (it.id == jobId) it.copy(done = done) else it }
    }
    override suspend fun deleteJob(groupId: String, eventId: String, jobId: String) { jobLog += "remove $jobId"; jobList = jobList.filter { it.id != jobId } }
    var proposalList = emptyList<org.famlogic.core.api.models.CalendarProposal>()
    val proposalLog = mutableListOf<String>()
    override suspend fun proposals(groupId: String, eventId: String) = proposalList
    override suspend fun propose(groupId: String, eventId: String, request: org.famlogic.core.api.models.CreateCalendarProposalRequest): org.famlogic.core.api.models.CalendarProposal {
        proposalLog += "propose ${request.start} ${request.end} ${request.occurrenceKey}" + if (request.allDates == true) " every date" else ""
        return org.famlogic.core.api.models.CalendarProposal("pr9", eventId, request.start, "m-g1", java.time.OffsetDateTime.parse("2026-12-23T08:00:00Z"), 0, 0, false, request.occurrenceKey, null, request.end).also { proposalList = proposalList + it }
    }
    override suspend fun voteProposal(groupId: String, proposalId: String, vote: org.famlogic.core.api.models.VoteCalendarProposalRequest.Vote) { proposalLog += "vote $proposalId ${vote.value}" }
    override suspend fun withdrawProposal(groupId: String, proposalId: String) { proposalLog += "withdraw $proposalId"; proposalList = proposalList.filter { it.id != proposalId } }
    override suspend fun applyProposal(groupId: String, proposalId: String, request: org.famlogic.core.api.models.ApplyCalendarProposalRequest): org.famlogic.core.api.models.CalendarEvent { proposalLog += "apply $proposalId ${request.baseRevision}"; return event }
    var hintList = emptyList<org.famlogic.core.api.models.CalendarHint>()
    var routineList = emptyList<org.famlogic.core.api.models.RoutineScheduleEntry>()
    val advice = mutableListOf<String>()
    override suspend fun hints(groupId: String, from: java.time.OffsetDateTime, to: java.time.OffsetDateTime): List<org.famlogic.core.api.models.CalendarHint> { advice += "hints"; return hintList }
    override suspend fun routineSchedule(groupId: String, from: java.time.OffsetDateTime, to: java.time.OffsetDateTime): List<org.famlogic.core.api.models.RoutineScheduleEntry> { advice += "routines"; return routineList }
    var leave = org.famlogic.core.api.models.CalendarLeaveBy()
    var trips = listOf(org.famlogic.core.api.models.SavedJourney("t1", "School run", "Cedar School", "p1", emptyList(), 25))
    val leaveLog = mutableListOf<String>()
    override suspend fun leaveBy(groupId: String, eventId: String) = leave
    override suspend fun setLeaveBy(groupId: String, eventId: String, request: org.famlogic.core.api.models.SetCalendarLeaveByRequest): org.famlogic.core.api.models.CalendarLeaveBy {
        leaveLog += "${request.travelMinutes}/${request.savedTripId}/${request.prepMinutes}/${request.bufferMinutes}"
        leave = org.famlogic.core.api.models.CalendarLeaveBy(request.travelMinutes ?: 25, request.prepMinutes, request.bufferMinutes); return leave
    }
    override suspend fun clearLeaveBy(groupId: String, eventId: String) { leaveLog += "clear"; leave = org.famlogic.core.api.models.CalendarLeaveBy() }
    override suspend fun savedTrips(groupId: String) = trips
    override suspend fun rsvpBy(groupId: String, eventId: String) = rsvpDue
    override suspend fun setRsvpBy(groupId: String, eventId: String, dueAt: java.time.OffsetDateTime?): java.time.OffsetDateTime? { rsvpDue = dueAt; return dueAt }
    override suspend fun setInvites(groupId: String, eventId: String, invites: List<Pair<String, Boolean>>): List<org.famlogic.core.api.models.CalendarInvite> {
        check(); savedInvites += invites
        inviteList = invites.map { (m, r) -> invite(m, r) }
        return inviteList
    }
    override suspend fun rsvp(groupId: String, eventId: String, response: CalendarRsvpRequest.Response, guests: Int, occurrence: String?) {
        check(); rsvps += listOf(response, guests, occurrence)
        inviteList = inviteList.map { if (it.member == "m-g1") it.copy(response = org.famlogic.core.api.models.CalendarInvite.Response.valueOf(response.name), guests = guests) else it }
    }
    var rules: List<org.famlogic.core.api.models.CalendarShareRule> = emptyList()
    val savedRules = mutableListOf<List<org.famlogic.core.api.models.CalendarShareRule>>()
    override suspend fun sharing(groupId: String, calendarId: String) = rules.also { check() }
    override suspend fun setSharing(groupId: String, calendarId: String, rules: List<org.famlogic.core.api.models.CalendarShareRule>, changeId: String): org.famlogic.core.api.models.Calendar {
        check(); savedRules += rules; this.rules = rules
        return calendars.first { it.id == calendarId }
    }
    override suspend fun create(groupId: String, request: CreateCalendarEventRequest): CalendarEvent { check(); created += request; return event }
    override suspend fun edit(groupId: String, eventId: String, request: EditCalendarEventRequest): CalendarEvent { check(); edits += request; return event }
    override suspend fun dropped(groupId: String, eventId: String, request: EditCalendarEventRequest) = droppedDates
    override suspend fun delete(groupId: String, eventId: String) { check(); deleted += eventId }
    override suspend fun createCalendar(groupId: String, name: String, color: CreateCalendarRequest.Color, shared: Boolean): Calendar {
        check(); newCalendars += name
        return cedarCalendars[0].copy(id = "cal-new", name = name)
    }
}

fun invite(member: String, required: Boolean = false, response: org.famlogic.core.api.models.CalendarInvite.Response = org.famlogic.core.api.models.CalendarInvite.Response.awaiting, guests: Int = 0) =
    org.famlogic.core.api.models.CalendarInvite(member, required, response, guests, emptyMap())
