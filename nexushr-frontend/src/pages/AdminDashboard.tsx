import { useEffect, useState } from "react";
import { useNavigate } from "react-router-dom";
import {
  getAdminOverview,
  getCurrentEmployee,
  type AdminEmployeeRow,
  type EmployeeResponse,
} from "../api";
import {
  checkOut,
  officeCheckIn,
  startLunch,
  endLunch,
  getAttendanceByDate,
  dayCountedSeconds,
  dayExtraSeconds,
  formatHoursSeconds,
  isLunchBreak,
  isWindowsComputer,
  checkoutReasonLabel,
  type AttendanceRecord,
} from "../attendance";
import { asWorkspaceCompany, getWorkspaceCompany } from "../utils/workspace";
import "./Dashboard.css";

function todayIso() {
  const now = new Date();
  const month = String(now.getMonth() + 1).padStart(2, "0");
  const day = String(now.getDate()).padStart(2, "0");
  return `${now.getFullYear()}-${month}-${day}`;
}

function formatTimer(totalSeconds: number) {
  const safe = Math.max(0, totalSeconds);
  const hours = Math.floor(safe / 3600);
  const minutes = Math.floor((safe % 3600) / 60);
  const seconds = safe % 60;
  return `${hours}:${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}`;
}

function formatClock(value?: string | null) {
  if (!value) {
    return "—";
  }
  const match = value.match(/(\d{2}:\d{2})/);
  return match ? match[1] : value;
}

function isChairman(row: AdminEmployeeRow) {
  const text = `${row.designation ?? ""} ${row.department ?? ""}`.toLowerCase();
  return row.role === "SUPER_ADMIN"
    || text.includes("chairman")
    || text.includes("founder")
    || text.includes("head");
}

function punchLine(row: AdminEmployeeRow) {
  if (!row.checkInTime) {
    const status = (row.attendanceStatus || "").toUpperCase();
    if (status === "LEAVE") return "Leave";
    if (status === "WEEK_OFF") return "Week Off";
    if (status === "HOLIDAY") return "Holiday";
    if (status === "INACTIVE") return "Inactive";
    return "No check-in";
  }
  if (row.attendanceStatus === "LUNCH") return `In ${formatClock(row.checkInTime)} · On lunch`;
  if (row.attendanceStatus === "IDLE") {
    const reason = row.checkoutReason ? checkoutReasonLabel(row.checkoutReason) : "Idle checkout";
    return `In ${formatClock(row.checkInTime)} · Out ${formatClock(row.checkOutTime)} · ${reason}`;
  }
  if (!row.checkOutTime) return `In ${formatClock(row.checkInTime)} · Still in`;
  const reason = row.checkoutReason ? checkoutReasonLabel(row.checkoutReason) : "—";
  return `In ${formatClock(row.checkInTime)} · Out ${formatClock(row.checkOutTime)} · ${reason}`;
}

function statusLabel(status?: string | null) {
  switch ((status || "").toUpperCase()) {
    case "LEAVE":
      return "Leave";
    case "WEEK_OFF":
      return "Week Off";
    case "HOLIDAY":
      return "Holiday";
    case "OPEN":
      return "Still in";
    case "LUNCH":
      return "On lunch";
    case "IDLE":
      return "Idle checkout";
    case "CLOSED":
      return "Checked out";
    case "INACTIVE":
      return "Inactive";
    case "BLUE_FLAG":
      return "Missed checkout";
    case "NONE":
    case "":
      return "No punch";
    default:
      return status || "No punch";
  }
}

const TEAM_ORDER = ["HR", "TEAM-A", "TEAM-B", "TEAM-D", "TEAM-E", "TEAM-G", "Architecture", "Admin", "Operations", "Sales", "Software", "Technical"];

function teamGroups(rows: AdminEmployeeRow[]) {
  const groups = new Map<string, AdminEmployeeRow[]>();
  for (const row of rows) {
    const name = row.department?.trim() || "Team";
    const list = groups.get(name) ?? [];
    list.push(row);
    groups.set(name, list);
  }
  return [...groups.entries()].sort(([left], [right]) => {
    const leftAt = TEAM_ORDER.indexOf(left);
    const rightAt = TEAM_ORDER.indexOf(right);
    if (leftAt === -1 && rightAt === -1) return left.localeCompare(right);
    if (leftAt === -1) return 1;
    if (rightAt === -1) return -1;
    return leftAt - rightAt;
  });
}

export default function AdminDashboard() {
  const navigate = useNavigate();
  const company = getWorkspaceCompany();
  const [rows, setRows] = useState<AdminEmployeeRow[]>([]);
  const [me, setMe] = useState<EmployeeResponse | null>(null);
  const [myRecord, setMyRecord] = useState<AttendanceRecord | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(true);
  const [now, setNow] = useState(() => new Date());
  const [punching, setPunching] = useState(false);
  const [punchNote, setPunchNote] = useState("");
  const [refreshTick, setRefreshTick] = useState(0);

  useEffect(() => {
    const timer = window.setInterval(() => setNow(new Date()), 1000);
    return () => window.clearInterval(timer);
  }, []);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setError("");
    void Promise.all([
      getAdminOverview(),
      getCurrentEmployee().catch(() => null),
      getAttendanceByDate(todayIso()).catch(() => [] as AttendanceRecord[]),
    ])
      .then(([overview, person, attendance]) => {
        if (cancelled) {
          return;
        }
        setRows(overview.rows ?? []);
        setMe(person);
        const rows = Array.isArray(attendance) ? attendance : [];
        setMyRecord(person?.id ? rows.find((r) => r.employee?.id === person.id) ?? null : null);
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setError(err instanceof Error ? err.message : "Unable to load the admin dashboard.");
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [company, refreshTick]);

  const people = rows.filter((row) => !company || asWorkspaceCompany(row.company) === company);
  const active = people.filter((row) => row.active);
  const chairmen = active.filter(isChairman);
  const managers = active.filter((row) => row.role === "MANAGER" && !isChairman(row));
  const staff = active.filter((row) => row.role === "EMPLOYEE");
  const hr = active.filter((row) => row.role === "HR" || row.role === "ADMIN" || row.role === "SUPER_ADMIN");
  const checkedIn = active.filter((row) => row.checkInTime && !row.checkOutTime);
  const signedInToday = staff.filter((row) => row.checkInTime);
  const onLunch = active.filter((row) => row.attendanceStatus === "LUNCH");
  const idleOut = active.filter((row) => row.attendanceStatus === "IDLE");
  const missingCheckIn = active.filter((row) =>
    !row.checkInTime &&
    !["WEEK_OFF", "HOLIDAY"].includes((row.attendanceStatus || "").toUpperCase())
  );
  const missingCheckOut = active.filter((row) => row.checkInTime && !row.checkOutTime && row.attendanceStatus !== "LUNCH");
  const companyName = company === "GORLE" ? "Gorle Group" : "CYOND";
  const displayName = me?.fullName?.trim() || "Admin";
  function reportsOf(person: AdminEmployeeRow, chairman: boolean) {
    const direct = people.filter((row) => row.reportingManagerId === person.id);
    if (chairman && direct.length === 0) {
      return managers.filter((row) => row.company === person.company);
    }
    return direct;
  }

  const windowsPunch = isWindowsComputer();
  const selfOpen = Boolean(myRecord?.checkInTime && !myRecord?.checkOutTime);
  const selfOut = Boolean(myRecord?.checkOutTime);
  const selfIdleOut = myRecord?.attendanceStatus === "IDLE" && selfOut;
  const selfOnLunch = isLunchBreak(myRecord, now);
  const finishedDay = selfOut && !selfOnLunch && !selfIdleOut;
  const dayFull = dayCountedSeconds(myRecord, now) >= 9 * 60 * 60;
  const extraSeconds = dayExtraSeconds(myRecord, now);
  const lunchStarted = selfOnLunch ? new Date(String(myRecord?.checkOutTime)).getTime() : 0;
  const lunchSeconds = lunchStarted ? Math.max(0, Math.floor((now.getTime() - lunchStarted) / 1000)) : 0;
  const workSeconds =
    dayCountedSeconds(myRecord, now) + dayExtraSeconds(myRecord, now);
  const inactivitySeconds = (myRecord?.sessionIdleMinutes ?? 0) * 60;

  async function punchSelf(kind: "out" | "in" | "lunch-start" | "lunch-end") {
    if (!me) return;

    setPunching(true);
    setPunchNote("");

    try {
      const saved = await (
        kind === "out" ? checkOut()
        : kind === "in" ? officeCheckIn()
        : kind === "lunch-start" ? startLunch()
        : endLunch()
      );

      setMyRecord(saved);
      setPunchNote(
        kind === "out" ? "Checked out."
        : kind === "in" ? "Checked in."
        : kind === "lunch-start" ? "Lunch started. Working hours are paused."
        : "Lunch ended. Working hours continue."
      );
      setRefreshTick((value) => value + 1);
    } catch (err) {
      setPunchNote(
        err instanceof Error
          ? err.message.replace(/^Attendance API failed:\s*/i, "")
          : "The attendance action could not be saved."
      );
    } finally {
      setPunching(false);
    }
  }

  return (
    <div className="hr-home admin-dashboard">
      <header className="hr-home-head">
        <div>
          <p className="eyebrow">Administration · {companyName}</p>
          <h2>Good day, {displayName}</h2>
          <p>As of {now.toLocaleTimeString("en-IN", { hour: "2-digit", minute: "2-digit" })} · company control center</p>
        </div>
        <time dateTime={now.toISOString()}>
          {now.toLocaleDateString("en-IN", { weekday: "short", day: "2-digit", month: "short", year: "numeric" })}
        </time>
      </header>

      {error && <p className="page-alert">{error}</p>}



      <section className="hr-kpis">
        <button type="button" onClick={() => navigate("/employees")}>
          <span>Employees</span>
          <strong>{staff.length}</strong>
          <em>{companyName}</em>
        </button>
        <button type="button" onClick={() => navigate("/admin/users")}>
          <span>HR and admin</span>
          <strong>{hr.length}</strong>
          <em>this company</em>
        </button>
        <button type="button" onClick={() => navigate("/admin/users")}>
          <span>Managers</span>
          <strong>{managers.length}</strong>
          <em>team leaders</em>
        </button>
        <button type="button" onClick={() => navigate("/admin/companies")}>
          <span>Chairman</span>
          <strong>{chairmen.length}</strong>
          <em>founder</em>
        </button>
        <button type="button" onClick={() => navigate("/attendance")}>
          <span>Still in</span>
          <strong>{checkedIn.length}</strong>
          <em>checked in now</em>
        </button>
        <button type="button" onClick={() => navigate("/attendance")}>
          <span>On lunch</span>
          <strong>{onLunch.length}</strong>
          <em>today</em>
        </button>
        <button type="button" onClick={() => navigate("/attendance")}>
          <span>Missing check-in</span>
          <strong>{missingCheckIn.length}</strong>
          <em>today</em>
        </button>
        <button type="button" onClick={() => navigate("/attendance")}>
          <span>Still open</span>
          <strong>{missingCheckOut.length}</strong>
          <em>not checked out</em>
        </button>
        <button type="button" onClick={() => navigate("/attendance")}>
          <span>Idle checkout</span>
          <strong>{idleOut.length}</strong>
          <em>30+ min idle</em>
        </button>
      </section>

      <section className="hr-card hr-lunch">
        <div>
          <strong>My attendance</strong>
          <p className="hr-empty">Check out does not start lunch. Click Start lunch yourself. After 9 hours, check out and extra hours show here.</p>
        </div>
        <div className="hr-timer" aria-live="polite">
          <span>{selfIdleOut ? "Checked out" : selfOnLunch ? "Lunch timer" : finishedDay && dayFull ? "Extra hours" : finishedDay ? "Checked out" : "Work timer"}</span>
          <strong>{selfOnLunch ? formatTimer(lunchSeconds) : finishedDay && dayFull ? formatHoursSeconds(extraSeconds) : formatTimer(workSeconds)}</strong>
          <em>{selfIdleOut ? "Desktop was idle for more than 30 minutes. Check in again to continue." : selfOnLunch ? "1 hour is paid. Extra time stays a break." : finishedDay && dayFull ? (extraSeconds > 0 ? "Extra hours after the 9 hour day." : "Working hours are complete.") : finishedDay ? "Checked out. Lunch starts only from Start lunch." : selfOpen ? "Click Start lunch to pause. Check out does not start lunch." : "Check in to start the day."}</em>
        </div>
        <div className="attendance-actions">
          <button className="primary-button" type="button" disabled={punching || !windowsPunch || !me || selfOpen} onClick={() => void punchSelf("in")}>
            Check in
          </button>
          <button className="secondary-button" type="button" disabled={punching || !windowsPunch || !me || !selfOpen} onClick={() => void punchSelf("out")}>
            Check out
          </button>
          <button className="secondary-button" type="button" disabled={punching || !windowsPunch || !me || !selfOpen || dayFull} onClick={() => void punchSelf("lunch-start")}>
            Start lunch
          </button>
          <button className="secondary-button" type="button" disabled={punching || !windowsPunch || !me || !selfOnLunch} onClick={() => void punchSelf("lunch-end")}>
            End lunch
          </button>
        </div>
        {!windowsPunch && <p className="hr-empty">Check in and check out work on a Windows or Mac computer.</p>}
        <div className="hr-attendance-meta">
          <span>Working hours: {formatTimer(workSeconds)}</span>
          <span>Lunch: {selfOnLunch ? formatTimer(lunchSeconds) : `${myRecord?.breakMinutes ?? 0}m`}</span>
          <span>Inactivity: {formatTimer(inactivitySeconds)}</span>
          <span>Overtime: {formatHoursSeconds(extraSeconds)}</span>
        </div>
        {punchNote && <p className="hr-empty">{punchNote}</p>}
      </section>

      <section className="hr-card">
        <div className="hr-card-title">
          <h3>Teams</h3>
        </div>
        <p>
          {company === "GORLE"
            ? "Gorle admin panel. Switch Entity for the CYOND admin panel."
            : "CYOND admin panel. Switch Entity for the Gorle admin panel."}
        </p>
        {loading ? (
          <p className="hr-empty">Loading teams...</p>
        ) : active.length === 0 ? (
          <p className="hr-empty">No employees for this company.</p>
        ) : (
          <div className="team-board">
            {teamGroups(active).map(([department, members]) => (
              <article key={department} className="team-card">
                <h3>{department}</h3>
                <ul>
                  {members.map((person) => (
                    <li key={person.id}>
                      <strong>{person.fullName}</strong>
                      <span>
                        {[
                          person.designation || person.role,
                          person.role === "MANAGER" ? "Manager" : null,
                          person.employeeCode,
                        ].filter(Boolean).join(" · ")}
                      </span>
                    </li>
                  ))}
                </ul>
              </article>
            ))}
          </div>
        )}
      </section>

      <section className="hr-card">
        <div className="hr-card-title">
          <h3>Checked in today</h3>
        </div>
        <p>
          {companyName} employees who checked in today. Check out does not start lunch. Idle over 30 minutes checks them out.
        </p>
        {loading ? (
          <p className="hr-empty">Loading today's check-ins...</p>
        ) : signedInToday.length === 0 ? (
          <p className="hr-empty">No {companyName} employee has checked in today.</p>
        ) : (
          <ul className="admin-leader-people">
            {signedInToday.map((person) => (
              <li key={person.id}>
                <span>
                  <strong>{person.fullName}</strong>
                  {person.employeeCode ? ` · ${person.employeeCode}` : ""}
                  {` · ${statusLabel(person.attendanceStatus)}`}
                </span>
                <span>{punchLine(person)}</span>
              </li>
            ))}
          </ul>
        )}
      </section>

      <section className="hr-split">
        <article className="hr-card">
          <div className="hr-card-title">
            <h3>Heads</h3>
          </div>
          {loading ? (
            <p className="hr-empty">Loading the admin dashboard...</p>
          ) : chairmen.length === 0 ? (
            <p className="hr-empty">No head in this company yet.</p>
          ) : chairmen.map((person) => (
            <Leader key={person.id} person={person} reports={reportsOf(person, true)} />
          ))}
        </article>
        <article className="hr-card">
          <div className="hr-card-title">
            <h3>Managers</h3>
          </div>
          {loading ? (
            <p className="hr-empty">Loading managers...</p>
          ) : managers.length === 0 ? (
            <p className="hr-empty">No manager in this company.</p>
          ) : managers.map((person) => (
            <Leader key={person.id} person={person} reports={reportsOf(person, false)} />
          ))}
        </article>
      </section>
    </div>
  );
}

function Leader({ person, reports }: { person: AdminEmployeeRow; reports: AdminEmployeeRow[] }) {
  return (
    <div className="admin-leader">
      <h3>{person.fullName}</h3>
      <p className="admin-leader-meta">
        {person.designation || person.role}
        {person.department ? ` · ${person.department}` : ""}
        {person.employeeCode ? ` · ${person.employeeCode}` : ""}
      </p>
      <p className="admin-leader-meta">{punchLine(person)}</p>
      <ul className="admin-leader-people">
        {reports.map((report) => (
          <li key={report.id}>
            <span>
              <strong>{report.fullName}</strong>
              {report.designation ? ` · ${report.designation}` : ""}
            </span>
            <span>{punchLine(report)}</span>
          </li>
        ))}
        {reports.length === 0 && <li>No one reports to {person.fullName}.</li>}
      </ul>
    </div>
  );
}
