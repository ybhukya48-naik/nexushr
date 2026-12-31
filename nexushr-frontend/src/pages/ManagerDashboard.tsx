import { useEffect, useState } from "react";
import { getCurrentEmployee, getEmployees, type EmployeeResponse } from "../api";
import {
  checkOut,
  officeCheckIn,
  startLunch,
  endLunch,
  getAttendanceByDate,
  dayCountedSeconds,
  dayExtraSeconds,
  presenceSeconds,
  lunchCountedMinutes,
  formatHoursSeconds,
  isLunchBreak,
  isWindowsComputer,
  checkoutReasonLabel,
  shownCheckOut,
  type AttendanceRecord,
} from "../attendance";
import "./Dashboard.css";

function todayIso() {
  const now = new Date();
  const month = String(now.getMonth() + 1).padStart(2, "0");
  const day = String(now.getDate()).padStart(2, "0");
  return `${now.getFullYear()}-${month}-${day}`;
}

function clock(value?: string) {
  const match = String(value ?? "").match(/(\d{2}):(\d{2})/);
  return match ? `${match[1]}:${match[2]}` : "";
}

function formatTimer(totalSeconds: number) {
  const safe = Math.max(0, totalSeconds);
  const hours = Math.floor(safe / 3600);
  const minutes = Math.floor((safe % 3600) / 60);
  const seconds = safe % 60;
  return `${hours}:${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}`;
}

function asList<T>(value: unknown): T[] {
  return Array.isArray(value) ? value : [];
}

export default function ManagerDashboard() {
  const [me, setMe] = useState<EmployeeResponse | null>(null);
  const [team, setTeam] = useState<EmployeeResponse[]>([]);
  const [todayRows, setTodayRows] = useState<AttendanceRecord[]>([]);
  const [selfRecord, setSelfRecord] = useState<AttendanceRecord | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [refreshTick, setRefreshTick] = useState(0);
  const [punching, setPunching] = useState(false);
  const [punchNote, setPunchNote] = useState("");
  const [clockNow, setClockNow] = useState(() => new Date());

  useEffect(() => {
    const timer = window.setInterval(() => setClockNow(new Date()), 1000);
    return () => window.clearInterval(timer);
  }, []);

  useEffect(() => {
    let cancelled = false;
    const today = todayIso();
    Promise.all([
      getCurrentEmployee().catch(() => null),
      getEmployees().catch(() => [] as EmployeeResponse[]),
      getAttendanceByDate(today).catch(() => [] as AttendanceRecord[]),
    ])
      .then(([current, employees, attendance]) => {
        if (cancelled) return;
        setMe(current);
        // A manager can only see their direct reports (enforced by the backend).
        const myTeam = asList<EmployeeResponse>(employees).filter(
          (employee) => employee.active && current ? employee.reportingManagerId === current.id : false,
        );
        setTeam(myTeam);
        const allAttendance = asList<AttendanceRecord>(attendance);
        const teamIds = new Set(myTeam.map((m) => m.id));
        const rows = allAttendance.filter(
          (row) => row.employee && teamIds.has(row.employee.id),
        );
        setTodayRows(rows);
        setSelfRecord(
          current?.id
            ? allAttendance.find((row) => row.employee?.id === current.id) ?? null
            : null,
        );
      })
      .catch((err) => {
        if (!cancelled) setError(err instanceof Error ? err.message : "Unable to load the manager dashboard.");
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [refreshTick]);

  if (loading) {
    return (
      <div className="page-loading">
        <div className="loading-spinner"></div>
        <strong>Loading manager dashboard</strong>
      </div>
    );
  }

  const windowsPunch = isWindowsComputer();
  const myRecord = selfRecord;
  const selfOpen = Boolean(myRecord?.checkInTime && !myRecord?.checkOutTime);
  const selfOut = Boolean(myRecord?.checkOutTime);
  const idleOut = myRecord?.attendanceStatus === "IDLE" && selfOut;
  const onLunch = isLunchBreak(myRecord, clockNow);
  const finishedDay = selfOut && !onLunch && !idleOut;
  const dayFull = dayCountedSeconds(myRecord, clockNow) >= 9 * 60 * 60;
  const extraSeconds = dayExtraSeconds(myRecord, clockNow);
  const lunchStarted = onLunch ? new Date(String(myRecord?.checkOutTime)).getTime() : 0;
  const lunchSeconds = lunchStarted ? Math.max(0, Math.floor((clockNow.getTime() - lunchStarted) / 1000)) : 0;
  const activeWorkSeconds = presenceSeconds(myRecord, clockNow);
  const actualLunchSeconds = lunchCountedMinutes(myRecord, clockNow) * 60;
  const countedSeconds = dayCountedSeconds(myRecord, clockNow);

  async function punchSelf(kind: "out" | "in") {
    if (!me) return;
    setPunching(true);
    setPunchNote("");
    try {
      const fullDay = myRecord ? dayCountedSeconds(myRecord, new Date()) >= 9 * 60 * 60 : false;
      const endingLunch = kind === "in" && onLunch;
      await (kind === "out" ? checkOut(me.id) : officeCheckIn(me.id));
      setPunchNote(
        kind === "out"
          ? fullDay
            ? "Checked out. Extra hours after the 9 hour day stay on this day."
            : "Checked out. Lunch starts only when you click Start lunch."
          : endingLunch
            ? "Lunch ended. Working hours continue."
            : "Checked in. Working hours continue.",
      );
      setRefreshTick((v) => v + 1);
    } catch (err) {
      setPunchNote(err instanceof Error ? err.message.replace(/^Attendance API failed:\s*/i, "") : "The punch could not be saved.");
    } finally {
      setPunching(false);
    }
  }

  async function punchLunch(kind: "start" | "end") {
    if (!me) return;
    setPunching(true);
    setPunchNote("");
    try {
      await (kind === "start" ? startLunch() : endLunch());
      setPunchNote(kind === "start" ? "Lunch started. Working hours are paused." : "Lunch ended. Working hours continue.");
      setRefreshTick((v) => v + 1);
    } catch (err) {
      setPunchNote(err instanceof Error ? err.message.replace(/^Attendance API failed:\s*/i, "") : "Lunch punch could not be saved.");
    } finally {
      setPunching(false);
    }
  }

  function teamAttendance(employeeId?: number) {
    const row = todayRows.find((item) => item.employee?.id === employeeId);
    if (!row?.checkInTime) {
      const status = row?.attendanceStatus;
      const label = status === "LEAVE" ? "Leave"
        : status === "WEEK_OFF" ? "Week Off"
        : status === "HOLIDAY" ? "Holiday"
        : status === "INACTIVE" ? "Inactive"
        : "No check-in";
      return { in: "", out: "", status: label, hours: "0h 0m", overtime: "0h 0m 0s" };
    }
    const minutes = Math.floor(dayCountedSeconds(row, clockNow) / 60);
    const out = shownCheckOut(row);
    const status = row.attendanceStatus === "LUNCH"
      ? "On lunch"
      : row.attendanceStatus === "IDLE"
        ? "Idle checkout"
        : out
          ? "Checked out"
          : "Still in";
    return {
      in: clock(row.checkInTime),
      out: out ? clock(out) : "",
      status,
      hours: `${Math.floor(minutes / 60)}h ${minutes % 60}m`,
      reason: row.checkoutReason ? checkoutReasonLabel(row.checkoutReason) : "",
      overtime: formatHoursSeconds(dayExtraSeconds(row, clockNow)),
    };
  }

  const checkedInCount = team.filter((m) => todayRows.some((r) => r.employee?.id === m.id && r.checkInTime && !r.checkOutTime)).length;
  const onLunchCount = team.filter((m) => todayRows.some((r) => r.employee?.id === m.id && r.attendanceStatus === "LUNCH")).length;
  const missingCheckIn = team.filter((m) => !todayRows.some((r) => r.employee?.id === m.id && r.checkInTime)).length;

  return (
    <div className="hr-home">
      <header className="hr-home-head">
        <div>
          <p className="eyebrow">Manager  {me?.department || "Team"}</p>
          <h2>Good day, {me?.fullName?.trim() || "Manager"}</h2>
          <p>Your attendance and your team's status for today.</p>
        </div>
        <time dateTime={clockNow.toISOString()}>
          {clockNow.toLocaleDateString("en-IN", { weekday: "short", day: "2-digit", month: "short", year: "numeric" })}
        </time>
      </header>

      {error && <p className="page-alert">{error}</p>}

      <section className="hr-kpis">
        <button type="button">
          <span>Team size</span>
          <strong>{team.length}</strong>
          <em>direct reports</em>
        </button>
        <button type="button">
          <span>Checked in</span>
          <strong>{checkedInCount}</strong>
          <em>still in</em>
        </button>
        <button type="button">
          <span>On lunch</span>
          <strong>{onLunchCount}</strong>
          <em>today</em>
        </button>
        <button type="button">
          <span>Missing check-in</span>
          <strong>{missingCheckIn}</strong>
          <em>today</em>
        </button>
      </section>

      <section className="hr-card hr-lunch">
        <div>
          <strong>My attendance</strong>
          <p className="hr-empty">Check out does not start lunch. Click Start lunch yourself. After 9 hours, check out and extra hours show here.</p>
        </div>
        <div className="hr-timer" aria-live="polite">
          <span>{idleOut ? "Checked out" : onLunch ? "Lunch timer" : finishedDay && dayFull ? "Extra hours" : finishedDay ? "Checked out" : "Work timer"}</span>
          <strong>{onLunch ? formatTimer(lunchSeconds) : finishedDay && dayFull ? formatHoursSeconds(extraSeconds) : formatHoursSeconds(activeWorkSeconds)}</strong>
          <em>{idleOut ? "Desktop was idle for more than 30 minutes. Check in again to continue." : onLunch ? "Actual lunch is included in paid hours, up to 60 minutes. Daily paid hours are capped at 9 hours." : finishedDay && dayFull ? (extraSeconds > 0 ? "Extra hours after the 9 hour day." : "Working hours are complete.") : finishedDay ? "Checked out. Lunch starts only from Start lunch." : selfOpen ? "Click Start lunch to pause. Check out does not start lunch." : "Check in to start the day."}</em>
        </div>
        <div className="manager-attendance-breakdown">
          <div>
            <span>Active work</span>
            <strong>{formatHoursSeconds(activeWorkSeconds)}</strong>
          </div>
          <div>
            <span>Paid lunch</span>
            <strong>{formatHoursSeconds(actualLunchSeconds)}</strong>
          </div>
          <div>
            <span>Counted hours</span>
            <strong>{formatHoursSeconds(countedSeconds)}</strong>
          </div>
          <div>
            <span>Overtime</span>
            <strong>{formatHoursSeconds(extraSeconds)}</strong>
          </div>
        </div>
        <div className="attendance-actions">
          <button className="primary-button" type="button" disabled={punching || !windowsPunch || !me || selfOpen} onClick={() => void punchSelf("in")}>
            Check in
          </button>
          <button className="secondary-button" type="button" disabled={punching || !windowsPunch || !me || !selfOpen} onClick={() => void punchSelf("out")}>
            Check out
          </button>
          <button className="secondary-button" type="button" disabled={punching || !windowsPunch || !me || !selfOpen || dayFull} onClick={() => void punchLunch("start")}>
            Start lunch
          </button>
          <button className="secondary-button" type="button" disabled={punching || !windowsPunch || !me || !onLunch} onClick={() => void punchLunch("end")}>
            End lunch
          </button>
        </div>
        {!windowsPunch && <p className="hr-empty">Check in and check out work on a Windows or Mac computer.</p>}
        {punchNote && <p className="hr-empty">{punchNote}</p>}
      </section>

      <section className="hr-card">
        <div className="hr-card-title">
          <h3>My team  today's attendance</h3>
          <span className="hr-empty">Read-only view of your assigned team.</span>
        </div>
        {team.length === 0 ? (
          <p className="hr-empty">No team members are assigned to you yet. Ask HR to assign employees to you as their reporting manager.</p>
        ) : (
          <div className="hr-table-wrap">
            <table className="hr-table">
              <thead>
                <tr>
                  <th>Employee</th>
                  <th>Designation</th>
                  <th>Check in</th>
                  <th>Check out</th>
                  <th>Checkout reason</th>
                  <th>Status</th>
                  <th>Counted hours</th>
                  <th>Overtime</th>
                </tr>
              </thead>
              <tbody>
                {team.map((member) => {
                  const att = teamAttendance(member.id);
                  return (
                    <tr key={member.id}>
                      <td><strong>{member.fullName}</strong><br /><span className="hr-empty">{member.employeeCode}</span></td>
                      <td>{member.designation || member.department}</td>
                      <td>{att.in}</td>
                      <td>{att.out}</td>
                      <td>{att.reason}</td>
                      <td>{att.status}</td>
                      <td>{att.hours}</td>
                      <td>{att.overtime}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}


