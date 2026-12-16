import { isCompanyMatch } from "../utils/company";
import { getWorkspaceCompany } from "../utils/workspace";
import { API_BASE, clearWebsiteSession } from "../api";
import { useEffect, useState } from "react";
import {
  getCurrentEmployee,
  getEmployees,
  type EmployeeResponse,
} from "../api";

export interface AttendanceRecord {
  id: number;
  employee: EmployeeResponse;
  attendanceDate: string;
  checkInTime?: string;
  checkOutTime?: string;
  workMinutes: number;
  lateArrivalMinutes: number;
  overtimeMinutes: number;
  sessionStartedAt?: string | null;
  closedWorkMinutes?: number;
  breakMinutes?: number;
  manualLunch?: boolean;
  lunchStartedAt?: string | null;
  lastActivityAt?: string | null;
  attendanceStatus?: string | null;
  lateWarning?: boolean;
  yellowFlag?: boolean;
  redFlag?: boolean;
  blueFlag?: boolean;
  deductedMinutes?: number;
  penaltyNote?: string | null;
  selfieCaptured?: boolean;
  sessionIdleMinutes?: number;
  siteTitle?: string | null;
  siteLocation?: string | null;
  siteApprovalStatus?: string | null;
}

export interface AttendanceMetrics {
  date: string;
  totalEmployees: number;
  present: number;
  checkedOut: number;
  late: number;
  overtime: number;
  workMinutes: number;
  overtimeMinutes: number;
}

function normalizeAttendanceDate(value?: string) {
  return String(value ?? "").trim().slice(0, 10);
}

function logoutDeadlineMs(record?: { attendanceDate?: string; checkInTime?: string } | null) {
  if (!record?.checkInTime) {
    return null;
  }
  const start = new Date(record.checkInTime);
  if (Number.isNaN(start.getTime())) {
    return null;
  }
  // 9-hour working period + 30-minute grace window before automatic check-out.
  return start.getTime() + (9 * 60 + 30) * 60 * 1000;
}

function istDateKey(now: Date) {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Kolkata",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(now);
}

function forgotCheckout(record?: { attendanceDate?: string; checkInTime?: string; checkOutTime?: string; manualLunch?: boolean } | null, now = new Date()) {
  const deadline = logoutDeadlineMs(record);
  const dateKey = String(record?.attendanceDate || record?.checkInTime || "").slice(0, 10);
  return Boolean(
    !record?.manualLunch
    && record?.checkInTime
    && !record.checkOutTime
    && deadline
    && now.getTime() >= deadline
    && /^\d{4}-\d{2}-\d{2}$/.test(dateKey)
    && dateKey < istDateKey(now),
  );
}

/** Office punches work on a Windows or Mac computer. A phone stays blocked. */
export function isWindowsComputer() {
  if (typeof navigator === "undefined") {
    return false;
  }
  const ua = navigator.userAgent || "";
  if (/Android|iPhone|iPad|iPod|Mobile|Windows Phone/i.test(ua)) {
    return false;
  }
  const platform = (navigator as Navigator & { userAgentData?: { platform?: string } }).userAgentData?.platform;
  if (platform) {
    return platform === "Windows" || platform === "macOS";
  }
  return /Windows NT|Macintosh|Mac OS X/i.test(ua);
}

/** A finished day has a check-out, or it is a previous day past the automatic logout deadline (9h30m from check-in). */
export function dayIsComplete(
  record?: { checkInTime?: string; checkOutTime?: string; attendanceDate?: string; manualLunch?: boolean } | null,
  now = new Date(),
) {
  if (!record?.checkInTime) {
    return false;
  }
  return Boolean(record.checkOutTime) || isCheckoutMissing(record, now);
}

/** A missed check-out is a previous day still open past the automatic logout deadline (9h30m after check-in). Signing out of the site is not a check-out. */
export function isCheckoutMissing(
  record?: { checkInTime?: string; checkOutTime?: string; attendanceDate?: string; manualLunch?: boolean } | null,
  now = new Date(),
) {
  return forgotCheckout(record, now);
}

/** Checkout to show. A forgotten previous day closes at the automatic logout deadline (9h30m after check-in). */
export function shownCheckOut(
  record?: { checkInTime?: string; checkOutTime?: string; attendanceDate?: string; manualLunch?: boolean } | null,
  now = new Date(),
) {
  if (record?.checkOutTime) {
    return record.checkOutTime;
  }
  if (!forgotCheckout(record, now)) {
    return undefined;
  }
  const deadline = logoutDeadlineMs(record);
  return deadline == null ? undefined : new Date(deadline).toISOString();
}

export const DAY_PRESENCE_MINUTES = 9 * 60;

type PresenceRecord = (Pick<AttendanceRecord, "checkInTime" | "checkOutTime" | "breakMinutes" | "workMinutes" | "sessionStartedAt" | "attendanceStatus"> & {
  attendanceDate?: string;
  manualLunch?: boolean;
  lunchStartedAt?: string | null;
  closedWorkMinutes?: number;
  lastActivityAt?: string | null;
  employee?: EmployeeResponse;
}) | null;

/** Time on the clock, without counting hours past 9 toward the day. */
export function presenceMinutes(
  record?: PresenceRecord,
  now = new Date(),
) {
  if (record?.manualLunch) {
    return Math.floor(presenceSeconds(record, now) / 60);
  }
  if (!record?.checkInTime) {
    return Math.max(0, record?.workMinutes ?? 0);
  }
  const start = new Date(record.checkInTime);
  if (Number.isNaN(start.getTime())) {
    return Math.max(0, record.workMinutes ?? 0);
  }
  const deadline = logoutDeadlineMs(record);
  const pastLogout = forgotCheckout(record, now);
  const end = record.checkOutTime
    ? new Date(record.checkOutTime)
    : pastLogout && deadline != null
      ? new Date(deadline)
      : now;
  if (Number.isNaN(end.getTime()) || !end.getTime() || end.getTime() < start.getTime()) {
    return Math.max(0, record.workMinutes ?? 0);
  }
  const breakMinutes = Math.max(0, record.breakMinutes ?? 0);
  return Math.max(0, Math.floor((end.getTime() - start.getTime()) / 60000) - breakMinutes);
}

function paidLunchSeconds(record?: PresenceRecord, now = new Date()) {
  let seconds = Math.max(0, record?.breakMinutes ?? 0) * 60;
  if (record?.attendanceStatus === "LUNCH" && record.checkOutTime) {
    const lunchStart = new Date(record.checkOutTime).getTime();
    if (!Number.isNaN(lunchStart)) {
      seconds += Math.max(0, Math.floor((now.getTime() - lunchStart) / 1000));
    }
  }
  return Math.min(60 * 60, seconds);
}

export function dayCountedMinutes(
  record?: Parameters<typeof presenceMinutes>[0],
  now = new Date(),
) {
  return Math.floor(dayCountedSeconds(record, now) / 60);
}

/** Time after check-in plus 9 hours. Lunch inside those 9 hours does not hide it. */
export function dayExtraMinutes(
  record?: Parameters<typeof presenceMinutes>[0],
  now = new Date(),
) {
  return Math.floor(dayExtraSeconds(record, now) / 60);
}

const DAY_PRESENCE_SECONDS = DAY_PRESENCE_MINUTES * 60;

export function presenceSeconds(
  record?: PresenceRecord,
  now = new Date(),
) {
  if (record?.manualLunch) {
    const closed = Math.max(0, record.closedWorkMinutes ?? 0) * 60;
    if (record.checkOutTime || record.lunchStartedAt || !record.sessionStartedAt) {
      return closed;
    }
    const start = new Date(record.sessionStartedAt).getTime();
    const confirmed = record.lastActivityAt ? new Date(record.lastActivityAt).getTime() : start;
    const end = !record.employee?.siteVisitor && now.getTime() >= confirmed + 30 * 60_000
      ? confirmed : now.getTime();
    return closed + (Number.isNaN(start) ? 0 : Math.max(0, Math.floor((end - start) / 1000)));
  }
  if (!record?.checkInTime) {
    return Math.max(0, (record?.workMinutes ?? 0) * 60);
  }
  const start = new Date(record.checkInTime);
  if (Number.isNaN(start.getTime())) {
    return Math.max(0, (record.workMinutes ?? 0) * 60);
  }
  const deadline = logoutDeadlineMs(record);
  const pastLogout = forgotCheckout(record, now);
  const end = record.checkOutTime
    ? new Date(record.checkOutTime)
    : pastLogout && deadline != null
      ? new Date(deadline)
      : now;
  if (Number.isNaN(end.getTime()) || end.getTime() < start.getTime()) {
    return Math.max(0, (record.workMinutes ?? 0) * 60);
  }
  const breakSeconds = Math.max(0, (record.breakMinutes ?? 0) * 60);
  return Math.max(0, Math.floor((end.getTime() - start.getTime()) / 1000) - breakSeconds);
}

export function dayCountedSeconds(
  record?: Parameters<typeof presenceMinutes>[0],
  now = new Date(),
) {
  if (record?.manualLunch) {
    return Math.min(8 * 3600, presenceSeconds(record, now));
  }
  return Math.min(
    DAY_PRESENCE_SECONDS,
    presenceSeconds(record, now) + paidLunchSeconds(record, now),
  );
}

/** Lunch runs only after the employee clicks Start lunch. */
export function isLunchBreak(
  record?: PresenceRecord,
  _now = new Date(),
) {
  void _now;
  return record?.attendanceStatus === "LUNCH" &&
    Boolean(record.checkInTime && record.checkOutTime);
}

export function dayExtraSeconds(
  record?: PresenceRecord,
  now = new Date(),
) {
  if (!record?.checkInTime) return 0;
  if (record.manualLunch) {
    return Math.max(0, presenceSeconds(record, now) - 8 * 3600);
  }
  const paidSeconds = presenceSeconds(record, now) + paidLunchSeconds(record, now);
  return Math.max(0, paidSeconds - DAY_PRESENCE_SECONDS);
}

export function formatHoursSeconds(totalSeconds?: number) {
  const safe = Math.max(0, Math.floor(totalSeconds ?? 0));
  const hours = Math.floor(safe / 3600);
  const minutes = Math.floor((safe % 3600) / 60);
  const seconds = safe % 60;
  return `${hours}h ${minutes}m ${seconds}s`;
}

export function datesFrom(start: string, end: string) {
  const dates: string[] = [];
  const cursor = new Date(`${start}T00:00:00`);
  const last = new Date(`${end}T00:00:00`);
  if (Number.isNaN(cursor.getTime()) || Number.isNaN(last.getTime()) || cursor > last) {
    return end ? [end] : [];
  }
  while (cursor <= last) {
    const month = String(cursor.getMonth() + 1).padStart(2, "0");
    const day = String(cursor.getDate()).padStart(2, "0");
    dates.push(`${cursor.getFullYear()}-${month}-${day}`);
    cursor.setDate(cursor.getDate() + 1);
  }
  return dates;
}

export function clockedWorkMinutes(
  record?: PresenceRecord,
  now = new Date(),
) {
  if (record?.manualLunch) return Math.floor(presenceSeconds(record, now) / 60);
  if (!record?.checkInTime) {
    return Math.max(0, record?.workMinutes ?? 0);
  }
  const start = new Date(record.checkInTime);
  if (Number.isNaN(start.getTime())) {
    return Math.max(0, record.workMinutes ?? 0);
  }
  const deadline = logoutDeadlineMs(record);
  const pastLogout = forgotCheckout(record, now);
  const end = record.checkOutTime
    ? new Date(record.checkOutTime)
    : pastLogout && deadline != null
      ? new Date(deadline)
      : now;
  if (Number.isNaN(end.getTime())) {
    return Math.max(0, record.workMinutes ?? 0);
  }
  const breakMinutes = Math.max(0, record.breakMinutes ?? 0);
  const checkedIn = Math.max(
    0,
    Math.floor((end.getTime() - start.getTime()) / 60000) - breakMinutes,
  );
  let paidLunch = Math.min(60, breakMinutes);
  if (record.attendanceStatus === "LUNCH" && record.checkOutTime) {
    const lunchStart = new Date(record.checkOutTime).getTime();
    if (!Number.isNaN(lunchStart)) {
      paidLunch = Math.min(60, paidLunch + Math.max(
        0, Math.floor((now.getTime() - lunchStart) / 60000)
      ));
    }
  }
  return Math.min(540, checkedIn + paidLunch);
}

const DASHBOARD_SNAPSHOT = "nexushr_dashboard_snapshot";

export function readDashboardSnapshot(): { employee: EmployeeResponse; records: AttendanceRecord[] } | null {
  try {
    const parsed = JSON.parse(localStorage.getItem(DASHBOARD_SNAPSHOT) || "null");
    if (!parsed?.employee?.id || !Array.isArray(parsed.records)) {
      return null;
    }
    return {
      employee: parsed.employee as EmployeeResponse,
      records: parsed.records.filter((row: AttendanceRecord) => row?.attendanceDate),
    };
  } catch {
    return null;
  }
}

export function writeDashboardSnapshot(employee: EmployeeResponse, records: AttendanceRecord[]) {
  try {
    localStorage.setItem(DASHBOARD_SNAPSHOT, JSON.stringify({
      employee,
      records: records.slice(0, 40),
    }));
  } catch {
    // The page still works if the browser refuses the saved copy.
  }
}

export function readMyAttendanceCache() {
  return readDashboardSnapshot()?.records ?? [];
}

async function attendanceRequest<T>(
  path: string,
  options: RequestInit = {},
): Promise<T> {
  const token = localStorage.getItem("nexushr_token");
  const headers = new Headers(options.headers);
  headers.set("Content-Type", "application/json");

  if (token) {
    headers.set("Authorization", `Bearer ${token}`);
  }

  const response = await fetch(
    `${API_BASE}${path}`,
    { ...options, headers },
  );

  if (!response.ok) {
    let message = `Attendance API failed: ${response.status}`;

    try {
      const errorBody = await response.json();

      if (
        typeof errorBody?.message === "string" &&
        errorBody.message.trim()
      ) {
        message = errorBody.message;
      } else if (
        typeof errorBody?.detail === "string" &&
        errorBody.detail.trim()
      ) {
        message = errorBody.detail;
      } else if (
        typeof errorBody?.error === "string" &&
        errorBody.error.trim()
      ) {
        message = errorBody.error;
      }
    } catch {
      // Keep the HTTP status message when no JSON error body is available.
    }

    if (response.status === 401) {
      clearWebsiteSession();
      message = "Your session has expired. Please log in again.";
    }

    if (response.status === 403 && message.startsWith("Attendance API failed:")) {
      message = "You do not have permission to perform this action.";
    }

    if (
      response.status === 409 &&
      message === "Attendance API failed: 409"
    ) {
      message =
        "This attendance action conflicts with the current attendance record.";
    }

    throw new Error(message);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  return response.json();
}
export async function checkIn(
  employeeId?: number,
  place?: { latitude: number; longitude: number; accuracy?: number } | null,
) {
  const params = new URLSearchParams();
  if (employeeId != null) {
    params.set("employeeId", String(employeeId));
  }
  if (place) {
    params.set("latitude", String(place.latitude));
    params.set("longitude", String(place.longitude));
    if (Number.isFinite(place.accuracy)) {
      params.set("accuracyMeters", String(place.accuracy));
    }
  }
  const query = params.toString();
  return attendanceRequest<AttendanceRecord>(`/attendance/check-in${query ? `?${query}` : ""}`, {
    method: "POST",
  });
}

export function readOfficeLocation() {
  return new Promise<{ latitude: number; longitude: number; accuracy: number } | null>((resolve) => {
    if (!navigator.geolocation) {
      resolve(null);
      return;
    }
    let settled = false;
    const finish = (place: { latitude: number; longitude: number; accuracy: number } | null) => {
      if (settled) {
        return;
      }
      settled = true;
      resolve(place);
    };
    const timer = window.setTimeout(() => finish(null), 4000);
    navigator.geolocation.getCurrentPosition(
      (position) => {
        window.clearTimeout(timer);
        finish({
          latitude: position.coords.latitude,
          longitude: position.coords.longitude,
          accuracy: position.coords.accuracy,
        });
      },
      () => {
        window.clearTimeout(timer);
        finish(null);
      },
      { enableHighAccuracy: false, timeout: 3500, maximumAge: 300000 },
    );
  });
}

export async function officeCheckIn(employeeId?: number) {
  const place = await readOfficeLocation();
  return checkIn(employeeId, place);
}

export async function checkOut(employeeId?: number, lunch = false) {
  const params = new URLSearchParams();
  if (employeeId != null) {
    params.set("employeeId", String(employeeId));
  }
  if (lunch) {
    params.set("lunch", "true");
  }
  const query = params.toString();
  const endpoint = query ? `/attendance/check-out?${query}` : "/attendance/check-out";

  return attendanceRequest<AttendanceRecord>(endpoint, {
    method: "POST",
  });
}

export async function startLunch() {
  return attendanceRequest<AttendanceRecord>("/attendance/lunch/start", { method: "POST" });
}

export async function endLunch() {
  return attendanceRequest<AttendanceRecord>("/attendance/lunch/end", { method: "POST" });
}

async function postSiteSelfie(path: string, selfie: File, failure: string) {
  const token = localStorage.getItem("nexushr_token");
  const body = new FormData();
  body.append("selfie", selfie);
  const headers = new Headers();
  if (token) {
    headers.set("Authorization", `Bearer ${token}`);
  }
  const response = await fetch(`${API_BASE}${path}`, {
    method: "POST",
    headers,
    body,
  });
  if (!response.ok) {
    let message = failure;
    try {
      const errorBody = await response.json();
      message = errorBody?.message || errorBody?.detail || message;
    } catch {
      message = `${failure}: ${response.status}`;
    }
    throw new Error(message);
  }
  return response.json() as Promise<AttendanceRecord>;
}

export async function siteCheckIn(selfie: File) {
  return postSiteSelfie("/attendance/site-check-in", selfie, "Site check-in failed");
}

export async function siteCheckOut(selfie: File) {
  return postSiteSelfie("/attendance/site-check-out", selfie, "Site check-out failed");
}

export async function sendAttendanceHeartbeat() {
  return attendanceRequest<{ status: string }>("/attendance/heartbeat", {
    method: "POST",
  });
}

export interface AttendanceAuditEntry {
  id: number;
  employeeId: number;
  actorName: string;
  action: string;
  detail: string;
  attendanceDate?: string;
  createdAt: string;
}

export async function getAttendanceAudit(employeeId?: number) {
  const query = employeeId == null ? "" : `?employeeId=${encodeURIComponent(String(employeeId))}`;
  return attendanceRequest<AttendanceAuditEntry[]>(`/attendance/audit${query}`);
}

export async function biometricCheckIn() {
  return attendanceRequest<AttendanceRecord>(
    "/attendance/biometric/check-in",
    { method: "POST" },
  );
}

export async function biometricCheckOut() {
  return attendanceRequest<AttendanceRecord>(
    "/attendance/biometric/check-out",
    { method: "POST" },
  );
}

export interface DailyCheckInCount {
  date: string;
  checkedIn: number;
}

export async function getDailyCheckInCounts(company?: string) {
  const query = company ? `?company=${encodeURIComponent(company)}` : "";
  return attendanceRequest<DailyCheckInCount[]>(`/attendance/daily-counts${query}`);
}

export async function getAttendanceByDate(date: string) {
  return attendanceRequest<AttendanceRecord[]>(
    `/attendance?date=${encodeURIComponent(date)}`,
  );
}

export async function getAttendanceRange(from: string, to: string) {
  return attendanceRequest<AttendanceRecord[]>(
    `/attendance/range?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`,
  );
}

interface AttendanceMetricsApiResponse {
  date: string;
  totalEmployees: number;
  presentEmployees: number;
  checkedOutEmployees: number;
  lateEmployees: number;
  overtimeEmployees: number;
  totalWorkMinutes: number;
  totalOvertimeMinutes: number;
}

export async function getAttendanceMetrics(
  date: string,
): Promise<AttendanceMetrics> {
  const response = await attendanceRequest<AttendanceMetricsApiResponse>(
    `/attendance/metrics?date=${encodeURIComponent(date)}`,
  );

  return {
    date: response.date,
    totalEmployees: response.totalEmployees,
    present: response.presentEmployees,
    checkedOut: response.checkedOutEmployees,
    late: response.lateEmployees,
    overtime: response.overtimeEmployees,
    workMinutes: response.totalWorkMinutes,
    overtimeMinutes: response.totalOvertimeMinutes,
  };
}

export async function getEmployeeAttendance(employeeId: number) {
  return attendanceRequest<AttendanceRecord[]>(
    `/attendance/employee/${employeeId}`,
  );
}

export function HoursTotals({ records, now }: { records: AttendanceRecord[]; now: Date }) {
  const month = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
  const today = `${month}-${String(now.getDate()).padStart(2, "0")}`;
  const todayRow = records.find((row) => String(row.attendanceDate ?? "").slice(0, 10) === today);
  const inMonth = (row: AttendanceRecord) => {
    const date = String(row.attendanceDate ?? "").slice(0, 10);
    return date >= `${month}-01` && date <= today;
  };
  const monthRows = records.filter(inMonth);
  const monthSeconds = monthRows.reduce((sum, row) => sum + dayCountedSeconds(row, now), 0);
  const monthExtra = monthRows.reduce((sum, row) => sum + dayExtraSeconds(row, now), 0);
  const historySeconds = records.reduce((sum, row) => sum + dayCountedSeconds(row, now), 0);
  const historyExtra = records.reduce((sum, row) => sum + dayExtraSeconds(row, now), 0);
  const todayExtra = dayExtraSeconds(todayRow, now);
  return (
    <div className="hours-totals">
      <article>
        <span>Today working hours</span>
        <strong>{formatHoursSeconds(dayCountedSeconds(todayRow, now))}</strong>
        <em>Up to 8 working hours; flexible lunch is separate. Legacy records may use a 9-hour rule.</em>
      </article>
      <article>
        <span>Month working hours</span>
        <strong>{formatHoursSeconds(monthSeconds)}</strong>
        <em>1st through today; up to 8 working hours per manual-lunch day</em>
      </article>
      <article>
        <span>History total working hours</span>
        <strong>{formatHoursSeconds(historySeconds)}</strong>
        <em>Every recorded day; legacy records may use a 9-hour rule</em>
      </article>
      <article className="hours-extra">
        <span>Extra working hours</span>
        <strong>{formatHoursSeconds(todayExtra)}</strong>
        <em>Today. Separate from regular working hours.</em>
        <em>Month {formatHoursSeconds(monthExtra)}</em>
        <em>History {formatHoursSeconds(historyExtra)}</em>
      </article>
    </div>
  );
}

export function monthDateKeys(count = 30) {
  const dates: string[] = [];
  const now = new Date();
  for (let offset = count - 1; offset >= 0; offset -= 1) {
    const date = new Date(now.getFullYear(), now.getMonth(), now.getDate() - offset);
    const month = String(date.getMonth() + 1).padStart(2, "0");
    const day = String(date.getDate()).padStart(2, "0");
    dates.push(`${date.getFullYear()}-${month}-${day}`);
  }
  return dates;
}

export interface LeaveRequest {
  id?: number;
  employee: EmployeeResponse;
  startDate: string;
  endDate: string;
  reason: string;
  leaveType?: "CASUAL" | "SICK" | "EARNED" | "COMP_OFF" | "LOP" | string;
  siteTitle?: string | null;
  siteLatitude?: number | null;
  siteLongitude?: number | null;
  siteAccuracyMeters?: number | null;
  halfDay?: boolean;
  status: "PENDING" | "APPROVED" | "REJECTED";
}

export interface LeaveBalance {
  employeeId: number;
  annualEntitlementDays: number;
  usedDays: number;
  remainingDays: number;
}

export async function getLeaves(mine = false) {
  return attendanceRequest<LeaveRequest[]>(mine ? "/leaves/me" : "/leaves");
}

export async function createLeave(
  employeeId: number,
  startDate: string,
  endDate: string,
  reason: string,
  leaveType = "EARNED",
  halfDay = false,
  site?: { title: string; latitude: number; longitude: number; accuracy: number },
) {
  return attendanceRequest<LeaveRequest>("/leaves", {
    method: "POST",
    body: JSON.stringify({
      employee: { id: employeeId },
      startDate,
      endDate,
      reason,
      leaveType,
      halfDay,
      ...(site ? {
        siteTitle: site.title,
        siteLatitude: site.latitude,
        siteLongitude: site.longitude,
        siteAccuracyMeters: site.accuracy,
      } : {}),
    }),
  });
}

export async function updateLeaveStatus(
  id: number,
  status: "APPROVED" | "REJECTED",
) {
  return attendanceRequest<LeaveRequest>(
    `/leaves/${id}/status?status=${status}`,
    { method: "PATCH" },
  );
}

export async function getLeaveBalance(employeeId: number) {
  return attendanceRequest<LeaveBalance>(
    `/leaves/balance/${employeeId}`,
  );
}

export default function Attendance() {
  const getLocalDate = () => {
    const now = new Date();
    const offset = now.getTimezoneOffset();
    return new Date(now.getTime() - offset * 60000)
      .toISOString()
      .slice(0, 10);
  };

  const [date, setDate] = useState(getLocalDate());
  const [records, setRecords] = useState<AttendanceRecord[]>([]);
  const [metrics, setMetrics] = useState<AttendanceMetrics | null>(null);
  const [employees, setEmployees] = useState<EmployeeResponse[]>([]);
  const [selfEmployee, setSelfEmployee] = useState<EmployeeResponse | null>(null);
  const [selectedCompany, setSelectedCompany] = useState<string>(
    () => getWorkspaceCompany() ?? "CYOND",
  );
  useEffect(() => {
    const sync = () => setSelectedCompany(getWorkspaceCompany() ?? "CYOND");
    window.addEventListener("nexushr-company", sync);
    return () => window.removeEventListener("nexushr-company", sync);
  }, []);
  const [selectedEmployee, setSelectedEmployee] = useState("");
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [currentTime, setCurrentTime] = useState(() => new Date());
  const [rowFilter, setRowFilter] = useState("All");
  const [attendanceLoaded, setAttendanceLoaded] = useState(false);
  const [selfie, setSelfie] = useState<File | null>(null);
  const [history, setHistory] = useState<AttendanceRecord[]>(() => {
    const role = (localStorage.getItem("nexushr_role") ?? "").trim().toUpperCase();
    if (["ADMIN", "HR", "MANAGER", "SUPER_ADMIN"].includes(role)) {
      return [];
    }
    return readMyAttendanceCache();
  });
  const [audit, setAudit] = useState<AttendanceAuditEntry[]>([]);
  const currentUsername = (
    localStorage.getItem("nexushr_user") ?? ""
  ).trim().toLowerCase();

  const currentRole = (
    localStorage.getItem("nexushr_role") ?? ""
  ).trim().toUpperCase();

  const today = getLocalDate();

  const currentEmployee = selfEmployee ?? employees.find((employee) => {
    const username = currentUsername;
    const identityMatches =
      employee.employeeCode?.trim().toLowerCase() === username ||
      employee.email?.trim().toLowerCase() === username ||
      employee.fullName?.trim().toLowerCase() === username;
    return Boolean(employee.active) && identityMatches;
  });

  // Management users must explicitly select an employee before using
  // Check In / Check Out. "All employees" remains a view-only filter.
  const isManagementRole = ["ADMIN", "HR", "SUPER_ADMIN"].includes(currentRole);
  const canPunch = ["EMPLOYEE", "MANAGER", "HR", "ADMIN"].includes(currentRole);
  const siteVisitor = Boolean(currentEmployee?.siteVisitor);
  const officePunchAllowed = isWindowsComputer() || siteVisitor;
  const historyEmployeeId = isManagementRole
    ? selectedEmployee
    : (currentEmployee ? String(currentEmployee.id) : "");

  useEffect(() => {
    if (!isManagementRole) {
      return;
    }
    if (!historyEmployeeId) {
      setHistory([]);
      setAudit([]);
      return;
    }
    const id = Number(historyEmployeeId);
    void getEmployeeAttendance(id).then(setHistory).catch(() => setHistory([]));
    void getAttendanceAudit(id).then(setAudit).catch(() => setAudit([]));
  }, [historyEmployeeId, message, isManagementRole]);

  const historyPerson = employees.find(
    (employee) => String(employee.id) === String(historyEmployeeId),
  );

  const companyEmployees = employees.filter(
    (employee) =>
      employee.active === true &&
      (selectedCompany === "All Companies" ||
        isCompanyMatch(employee.companyCode, selectedCompany)),
  );

  const companyRecords = records.filter(
    (record) =>
      selectedCompany === "All Companies" ||
      isCompanyMatch(record.employee.companyCode, selectedCompany),
  );

  // Punch actions always apply to the authenticated user's own account.
  // Management employee selection remains a view-only filter.
  const actionEmployee = currentEmployee;

  // Check In / Check Out are today-only operations, so their button state
  // must always come from today's attendance record.
  const actionEmployeeRecord =
    actionEmployee && date === today
      ? records.find(
          (record) =>
            normalizeAttendanceDate(record.attendanceDate) === normalizeAttendanceDate(today) &&
            String(record.employee.id) === String(actionEmployee.id),
        )
      : undefined;

  const isToday = date === today;
  const sessionOpen = Boolean(
    actionEmployeeRecord?.checkInTime && !actionEmployeeRecord?.checkOutTime,
  );
  const canResume = Boolean(actionEmployeeRecord?.checkOutTime);
  const onLunch = Boolean(actionEmployeeRecord?.lunchStartedAt) ||
    isLunchBreak(actionEmployeeRecord, currentTime);
  const dayFull =
    dayCountedSeconds(actionEmployeeRecord, currentTime) >= DAY_PRESENCE_MINUTES * 60;



  const attendanceRows = companyEmployees
    .filter((employee) => employee.active === true)
    .filter(
      (employee) =>
        !selectedEmployee ||
        String(employee.id) === String(selectedEmployee),
    )
    .map((employee) => ({
      employee,
      record: companyRecords.find(
        (record) => String(record.employee.id) === String(employee.id),
      ),
    }));

  const visibleRows = attendanceRows.filter(({ record }) => {
    if (rowFilter === "Present") {
      return Boolean(record?.checkInTime);
    }
    if (rowFilter === "Late") {
      return (record?.lateArrivalMinutes ?? 0) > 0;
    }
    if (rowFilter === "No check-in") {
      return !record?.checkInTime;
    }
    return true;
  });


  function calculateFallbackMetrics(
    attendanceRecords: AttendanceRecord[],
  ): AttendanceMetrics {
    return {
      date,
      totalEmployees: employees.filter((employee) => employee.active === true).length,
      present: attendanceRecords.filter((record) => Boolean(record.checkInTime)).length,
      checkedOut: attendanceRecords.filter(
        (record) => Boolean(record.checkOutTime),
      ).length,
      late: attendanceRecords.filter(
        (record) => record.lateArrivalMinutes > 0,
      ).length,
      overtime: attendanceRecords.filter(
        (record) => record.overtimeMinutes > 0,
      ).length,
      workMinutes: attendanceRecords.reduce(
        (total, record) => total + (record.workMinutes || 0),
        0,
      ),
      overtimeMinutes: attendanceRecords.reduce(
        (total, record) => total + (record.overtimeMinutes || 0),
        0,
      ),
    };
  }

  async function load(options?: { keepMessage?: boolean }) {
    setLoading(true);
    setError("");
    if (!options?.keepMessage) {
      setMessage("");
    }
    setAttendanceLoaded(false);
    setSelfEmployee(null);

    try {
      const isManagementRole = ["ADMIN", "SUPER_ADMIN", "HR"].includes(
        currentRole,
      );

      if (!isManagementRole) {
        // Employee self-service:
        // resolve the authenticated employee through /employees/me,
        // then load only that employee's attendance records.
        const me = await getCurrentEmployee();
        setSelfEmployee(me);

        const employeeRecords = await getEmployeeAttendance(me.id);
        writeDashboardSnapshot(me, employeeRecords);
        setHistory(employeeRecords);

        console.log("[Attendance DEBUG] employee:", me.id, me.employeeCode);
        console.log("[Attendance DEBUG] today:", today);
        console.log("[Attendance DEBUG] selected date:", date);
        console.log("[Attendance DEBUG] employee records:", employeeRecords);

        const recordsForDate = employeeRecords.filter(
          (record) => normalizeAttendanceDate(record.attendanceDate) === normalizeAttendanceDate(date),
        );

        setEmployees([me]);
        setSelectedCompany(me.companyCode || "CYOND");
        setSelectedEmployee(String(me.id));
        setRecords(recordsForDate);
        setAttendanceLoaded(true);

        const employeeMetrics: AttendanceMetrics = {
          date,
          totalEmployees: 1,
          present: recordsForDate.filter((record) => Boolean(record.checkInTime)).length,
          checkedOut: recordsForDate.filter(
            (record) => Boolean(record.checkOutTime),
          ).length,
          late: recordsForDate.filter(
            (record) => record.lateArrivalMinutes > 0,
          ).length,
          overtime: recordsForDate.filter(
            (record) => record.overtimeMinutes > 0,
          ).length,
          workMinutes: recordsForDate.reduce(
            (total, record) => total + (record.workMinutes || 0),
            0,
          ),
          overtimeMinutes: recordsForDate.reduce(
            (total, record) => total + (record.overtimeMinutes || 0),
            0,
          ),
        };

        setMetrics(employeeMetrics);
        return;
      }

      // Management workflow remains unchanged.
      const [recordsResult, metricsResult, employeesResult, selfResult] =
        await Promise.allSettled([
          getAttendanceByDate(date),
          getAttendanceMetrics(date),
          getEmployees(),
          getCurrentEmployee(),
        ]);

      let recordsData: AttendanceRecord[] = [];
      let employeesData: EmployeeResponse[] = [];
      let metricsData: AttendanceMetrics | null = null;

      if (recordsResult.status === "fulfilled") {
        recordsData = recordsResult.value;
        setRecords(recordsData);
        setAttendanceLoaded(true);
      } else {
        setRecords([]);
      }

      if (employeesResult.status === "fulfilled") {
        employeesData = employeesResult.value;
      }

      if (selfResult.status === "fulfilled") {
        const selfEmployee = selfResult.value;
        setSelfEmployee(selfEmployee);

        if (!employeesData.some(
          (employee) => String(employee.id) === String(selfEmployee.id)
        )) {
          employeesData = [...employeesData, selfEmployee];
        }

        try {
          const selfRecords = await getEmployeeAttendance(selfEmployee.id);
          const ownDateRecord = selfRecords.find(
            (record) =>
              normalizeAttendanceDate(record.attendanceDate) === normalizeAttendanceDate(date)
          );

          if (
            ownDateRecord &&
            !recordsData.some(
              (record) =>
                String(record.employee.id) === String(selfEmployee.id) &&
                normalizeAttendanceDate(record.attendanceDate) === normalizeAttendanceDate(date)
            )
          ) {
            recordsData = [...recordsData, ownDateRecord];
          }
        } catch (selfAttendanceError) {
          console.warn("Could not load own attendance action state.", selfAttendanceError);
        }
      }

      setEmployees(employeesData);
      if (recordsResult.status === "fulfilled") {
        setRecords(recordsData);
      }

      if (metricsResult.status === "fulfilled") {
        metricsData = metricsResult.value;
        setMetrics(metricsData);
      } else {
        const availableEmployees =
          employeesData.length > 0 ? employeesData : employees;

        setMetrics({
          ...calculateFallbackMetrics(recordsData),
          totalEmployees: availableEmployees.length,
        });
      }

      const failures: string[] = [];

      if (recordsResult.status === "rejected") {
        failures.push("attendance records");
      }

      if (metricsResult.status === "rejected") {
        console.warn("Attendance metrics unavailable; using record totals.");
      }

      if (employeesResult.status === "rejected") {
        failures.push("employee directory");
      }

      if (failures.length > 0) {
        setError(
          `Some attendance information could not be loaded: ${failures.join(
            ", ",
          )}.`,
        );
      }

      if (metricsData) {
        setMetrics(metricsData);
      }
    } catch (err) {
      console.error(err);
      setError(
        err instanceof Error
          ? err.message
          : "Unable to load attendance information right now.",
      );
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void load();
  }, [date]);

  // Keep the attendance duration live while an employee is checked in.
  useEffect(() => {
    const hasOpenAttendance = records.some(
      (record) =>
        Boolean(record.checkInTime) &&
        !record.checkOutTime &&
        normalizeAttendanceDate(record.attendanceDate) === normalizeAttendanceDate(today),
    );

    if (!hasOpenAttendance) {
      return;
    }

    const timer = window.setInterval(() => {
      setCurrentTime(new Date());
    }, 1000);

    return () => window.clearInterval(timer);
  }, [records, today]);

  async function runAction(
    action: () => Promise<AttendanceRecord>,
    success: string,
  ) {
    setMessage("");
    setError("");

    if (!attendanceLoaded) {
      setError(
        "Attendance records are still loading. Please refresh and try again.",
      );
      return;
    }

    try {
      const saved = await action();
      const exactTime = formatTime(
        saved.checkOutTime || saved.sessionStartedAt || saved.checkInTime,
      );
      setRecords((current) => {
        const savedDate = normalizeAttendanceDate(saved.attendanceDate);
        const savedEmployeeId = String(saved.employee?.id ?? "");
        const rest = current.filter(
          (record) =>
            String(record.employee.id) !== savedEmployeeId ||
            normalizeAttendanceDate(record.attendanceDate) !== savedDate,
        );
        return [saved, ...rest];
      });
      setMessage(`${success.replace(/\.$/, "")} at ${exactTime}.`);
      setSelfie(null);
      await load({ keepMessage: true });
    } catch (err) {
      console.error(err);
      setError(
        err instanceof Error
          ? err.message.replace(/^Attendance API failed:\s*/i, "")
          : "Attendance action could not be completed.",
      );
    }
  }

  const visibleRecords = companyRecords.filter(
    (record) =>
      !selectedEmployee ||
      String(record.employee.id) === selectedEmployee,
  );

  const visibleMetrics: AttendanceMetrics = {
    ...calculateFallbackMetrics(selectedEmployee ? visibleRecords : companyRecords),
    totalEmployees: selectedEmployee
      ? 1
      : companyEmployees.filter((employee) => employee.active !== false).length,
  };

  function formatTime(value?: string) {
    if (!value) {
      return "-";
    }

    const match = String(value).match(/(\d{2}):(\d{2}):(\d{2})/);
    if (!match) {
      return value;
    }

    return `${match[1]}:${match[2]}:${match[3]}`;
  }

  function formatDate(value: string) {
    const parsed = new Date(`${value}T00:00:00`);

    if (Number.isNaN(parsed.getTime())) {
      return value;
    }

    return parsed.toLocaleDateString("en-IN", {
      day: "2-digit",
      month: "short",
      year: "numeric",
    });
  }


  function formatAsHours(totalMinutes: number) {
    const safe = Math.max(0, Math.round(totalMinutes));
    const hours = Math.floor(safe / 60);
    const minutes = safe % 60;
    if (minutes === 0) {
      return `${hours}h`;
    }
    return `${hours}h ${minutes}m`;
  }

  function elapsedSeconds(record?: AttendanceRecord) {
    if (!record?.checkInTime) {
      return null;
    }

    const start = new Date(record.checkInTime);
    if (Number.isNaN(start.getTime())) {
      return null;
    }

    const end = record.checkOutTime
      ? new Date(record.checkOutTime)
      : currentTime;
    if (Number.isNaN(end.getTime())) {
      return null;
    }

    return Math.max(0, Math.floor((end.getTime() - start.getTime()) / 1000));
  }

  function workAndBreak(record?: AttendanceRecord) {
    if (!record?.checkInTime) {
      return { work: "-", breakTime: "-" };
    }

    if (record.manualLunch) {
      const currentBreak = record.lunchStartedAt
        ? Math.max(0, Math.floor((currentTime.getTime() - new Date(record.lunchStartedAt).getTime()) / 60000))
        : 0;
      return {
        work: formatAsHours(clockedWorkMinutes(record, currentTime)),
        breakTime: formatAsHours((record.breakMinutes ?? 0) + currentBreak),
      };
    }
    const closedSeconds = Math.max(0, record.closedWorkMinutes ?? 0) * 60;
    const breakSeconds = Math.max(0, record.breakMinutes ?? 0) * 60;
    const lunchSeconds = 60 * 60;
    const open = Boolean(record.checkInTime) && !record.checkOutTime;
    const payable = (activeSeconds: number) =>
      activeSeconds + Math.min(lunchSeconds, breakSeconds);

    if (open) {
      const start = new Date(record.checkInTime);
      const sinceCheckIn = Number.isNaN(start.getTime())
        ? 0
        : Math.max(0, Math.floor((currentTime.getTime() - start.getTime()) / 1000));
      return {
        work: formatAsHours(Math.floor(Math.max(0, sinceCheckIn - breakSeconds) / 60)),
        breakTime: formatAsHours(Math.floor(breakSeconds / 60)),
      };
    }

    if ((record.closedWorkMinutes ?? 0) > 0 || (record.breakMinutes ?? 0) > 0) {
      return {
        work: formatAsHours(Math.floor(payable(closedSeconds) / 60)),
        breakTime: formatAsHours(Math.floor(breakSeconds / 60)),
      };
    }

    const elapsed = elapsedSeconds(record);
    return {
      work: elapsed == null ? "-" : formatAsHours(Math.floor(payable(elapsed) / 60)),
      breakTime: formatAsHours(0),
    };
  }

  return (
    <>
      <div className="page-heading attendance-heading">
        <div>
          <p className="eyebrow">{isManagementRole ? "Attendance" : "My Attendance"}</p>
          <h2>{isManagementRole ? "Attendance" : "My Attendance"}</h2>
          <p>
            {canPunch
              ? "Check in when you arrive. Check out does not start lunch. Click Start lunch yourself, then End lunch when you are back. After 9 hours, extra hours show. Desktop idle over 30 minutes checks you out."
              : "Company attendance. Check in, check out, and Start lunch stay on each person's own Home."}
          </p>
        </div>

        {canPunch && (
        <div className="attendance-actions">
          {!officePunchAllowed && (
            <p>Check in and check out work on a Windows or Mac computer. A phone cannot punch. Signing out of the site does not check you out.</p>
          )}
          {siteVisitor && (
            <label className="secondary-button">
              Site selfie
              <input
                type="file"
                accept="image/*"
                capture="user"
                style={{ display: "block", marginTop: 8 }}
                onChange={(event) => setSelfie(event.target.files?.[0] ?? null)}
              />
            </label>
          )}
          <button
            className="secondary-button"
            onClick={() =>
              void runAction(
                () => siteVisitor
                  ? siteCheckIn(selfie as File)
                  : officeCheckIn(),
                "Check-in completed successfully.",
              )
            }
            disabled={
              !officePunchAllowed ||
              loading ||
              !attendanceLoaded ||
              !isToday ||
              !actionEmployee ||
              sessionOpen ||
              (siteVisitor && !selfie)
            }
            title={
              sessionOpen
                ? "Already checked in. Check out before checking in again."
                : siteVisitor && !selfie
                  ? "Site visitors add a selfie, then check in."
                  : canResume
                    ? "Check in again to resume working time."
                    : undefined
            }
          >
            {loading
              ? "Checking..."
              : sessionOpen
                ? `Checked in ${formatTime(actionEmployeeRecord?.checkInTime)}`
                : canResume
                  ? "Check in again"
                  : "Check in"}
          </button>

          <button
            className="primary-button"
            onClick={() =>
              void runAction(
                () => siteVisitor
                  ? siteCheckOut(selfie as File)
                  : checkOut(),
                "Check-out completed successfully.",

              )
            }
            disabled={
              !officePunchAllowed ||
              loading ||
              !attendanceLoaded ||
              !isToday ||
              !actionEmployee ||
              !sessionOpen ||
              Boolean(actionEmployeeRecord?.lunchStartedAt) ||
              (siteVisitor && !selfie)
            }
            title={
              !officePunchAllowed
                ? "Check-out works on a Windows or Mac computer. A phone cannot punch."
                : !isToday
                ? "Check-out is available only for today."
                : !sessionOpen
                  ? "Check in before checking out."
                  : actionEmployeeRecord?.lunchStartedAt
                    ? "End lunch before checking out."
                  : siteVisitor && !selfie
                    ? "Site visitors take a selfie, then check out."
                    : undefined
            }
          >
            {loading
              ? "Checking..."
              : sessionOpen
                ? "Check out"
                : actionEmployeeRecord?.checkOutTime
                  ? `Checked out ${formatTime(actionEmployeeRecord.checkOutTime)}`
                  : "Check out"}
          </button>

          <button
            className="secondary-button"
            onClick={() =>
              void runAction(
                () => startLunch(),
                "Lunch started. Working hours are paused.",
              )
            }
            disabled={
              !officePunchAllowed ||
              loading ||
              !attendanceLoaded ||
              !isToday ||
              !actionEmployee ||
              !sessionOpen ||
              onLunch ||
              dayFull ||
              siteVisitor
            }
            title={
              !officePunchAllowed
                ? "Lunch works on a Windows or Mac computer. A phone cannot punch."
                : !actionEmployee
                ? "Select an employee, then check out for lunch."
                : dayFull
                  ? "Working hours are complete. Check out to keep extra hours. Lunch does not start."
                : !sessionOpen
                  ? "Check in first."
                  : "Start lunch to pause working hours."
            }
          >
            Start lunch
          </button>

          <button
            className="secondary-button"
            onClick={() =>
              void runAction(
                () => endLunch(),
                "Lunch ended. Working hours continue.",
              )
            }
            disabled={
              !officePunchAllowed ||
              loading ||
              !attendanceLoaded ||
              !isToday ||
              !actionEmployee ||
              !onLunch ||
              siteVisitor
            }
            title={
              !actionEmployee
                ? "Select an employee, then check in after lunch."
                : !onLunch
                  ? "Start lunch first."
                  : "End lunch to resume working hours."
            }
          >
            End lunch
          </button>
        </div>
        )}
      </div>

      <section className="panel attendance-toolbar-panel">
        <div className="attendance-toolbar-header">
          <div>
            <p className="eyebrow">Today</p>
            <h3>Find a day</h3>
            <p>Choose a date and employee.</p>
          </div>

          <button
            className="secondary-button attendance-refresh"
            onClick={() => void load()}
            disabled={loading}
          >
            {loading ? "Loading..." : "Refresh"}
          </button>
        </div>

        <div className="attendance-toolbar">
          <label>
            <span>Date</span>
            <input
              type="date"
              value={date}
              onChange={(event) => setDate(event.target.value)}
            />
          </label>

          <label>
            <span>Employee</span>
            <select
              value={selectedEmployee}
              onChange={(event) => setSelectedEmployee(event.target.value)}
              disabled={!isManagementRole}
            >
              {isManagementRole && (
                <option value="">All employees</option>
              )}

              {companyEmployees.map((employee) => (
                <option key={employee.id} value={employee.id}>
                  {employee.fullName} - {employee.employeeCode}
                </option>
              ))}
            </select>
          </label>

          <label>
            <span>Status</span>
            <select value={rowFilter} onChange={(event) => setRowFilter(event.target.value)}>
              <option>All</option>
              <option>Present</option>
              <option>Late</option>
              <option>No check-in</option>
            </select>
          </label>

          <div className="attendance-selected-date">
            <span>Viewing</span>
            <strong>{formatDate(date)}</strong>
          </div>
        </div>
      </section>

      {message && (
        <div className="attendance-notice attendance-notice-success">
          <strong></strong>
          <span>{message}</span>
        </div>
      )}

      {error && (
        <div className="attendance-notice attendance-notice-warning">
          <strong>!</strong>
          <span>{error}</span>
        </div>
      )}

      {canPunch && isToday && (
        <div className="ux-clock">
          <div>
            <span>{formatDate(date)} · General shift 9:30–6:30 · {onLunch ? "On lunch" : sessionOpen ? "Checked in" : canResume ? "Checked out" : "Not checked in"}</span>
            <strong>
              {String(Math.floor((actionEmployeeRecord ? clockedWorkMinutes(actionEmployeeRecord, currentTime) : 0) / 60)).padStart(2, "0")}
              :
              {String((actionEmployeeRecord ? clockedWorkMinutes(actionEmployeeRecord, currentTime) : 0) % 60).padStart(2, "0")}
            </strong>
            <em>{actionEmployeeRecord?.attendanceStatus === "IDLE"
              ? "Checked out because the desktop was idle. Check in again to continue."
              : onLunch
                ? "Lunch timer is running. End lunch when you are back."
                : (actionEmployeeRecord ? dayExtraMinutes(actionEmployeeRecord, currentTime) : 0) > 0
                  ? `Extra ${formatAsHours(dayExtraMinutes(actionEmployeeRecord, currentTime))} is not counted in the 9 hour day.`
                  : sessionOpen
                    ? (dayFull
                      ? "9 hours are complete. Extra hours show until you check out."
                      : "A day is 9 hours. Click Start lunch to pause working hours.")
                    : actionEmployeeRecord?.checkOutTime
                      ? (dayFull
                        ? "Checked out. Working hours are complete."
                        : "Checked out. Start lunch only when you need a lunch break.")
                      : "Check in to start the day."}</em>
          </div>
        </div>
      )}

      {metrics && (
        <div className="ux-balances">
          <article>
            <span>Present</span>
            <strong>{visibleMetrics.present.toLocaleString()}</strong>
          </article>
          <article>
            <span>Absent</span>
            <strong>{Math.max(0, visibleMetrics.totalEmployees - visibleMetrics.present).toLocaleString()}</strong>
          </article>
          <article>
            <span>Late</span>
            <strong>{visibleMetrics.late.toLocaleString()}</strong>
          </article>
          <article>
            <span>Missing out</span>
            <strong>{Math.max(0, visibleMetrics.totalEmployees - visibleMetrics.present).toLocaleString()}</strong>
          </article>
          <article>
            <span>On site</span>
            <strong>{companyRecords.filter((row) => row.checkInTime && row.employee?.siteVisitor).length}</strong>
          </article>
          <article>
            <span>Checked out</span>
            <strong>{visibleMetrics.checkedOut.toLocaleString()}</strong>
          </article>
        </div>
      )}

      <section className="panel attendance-records-panel">
        <div className="panel-header attendance-records-header">
          <div>
            <p className="eyebrow">Today</p>
            <h3>Who is in today</h3>
            <p>
              {loading
                ? "Loading attendance activity..."
                : `${attendanceRows.length} employee${
                    attendanceRows.length === 1 ? "" : "s"
                  } for ${formatDate(date)}`}
            </p>
          </div>

          <button
            type="button"
            className="panel-link"
            onClick={() => {
              const lines = ["Employee,Code,Date,Check in,Check out,Work,Late"];
              for (const { employee, record } of visibleRows) {
                const cells = [
                  employee.fullName,
                  employee.employeeCode,
                  date,
                  record?.checkInTime ?? "",
                  record?.checkOutTime ?? "",
                  record ? workAndBreak(record).work : "",
                  record?.checkInTime
                    ? (record.lateArrivalMinutes > 0 ? formatAsHours(record.lateArrivalMinutes) : "On time")
                    : "No check-in",
                ].map((value) => `"${String(value).replaceAll("\"", "\"\"")}"`);
                lines.push(cells.join(","));
              }
              const url = URL.createObjectURL(new Blob([lines.join("\n")], { type: "text/csv" }));
              const link = document.createElement("a");
              link.href = url;
              link.download = `attendance-${date}.csv`;
              link.click();
              URL.revokeObjectURL(url);
            }}
          >
            Export
          </button>
          {selectedEmployee && (
            <button
              className="panel-link"
              onClick={() => setSelectedEmployee("")}
            >
              View all
            </button>
          )}
        </div>

        <div className="employees-table-wrap attendance-table-wrap">
          <table className="employees-table attendance-table">
            <thead>
              <tr>
                <th>Employee</th>
                <th>Date</th>
                <th>Check in</th>
                <th>Check out</th>
                <th>Work Hours</th>
                <th>Break</th>
                <th>Late</th>
                <th>Overtime</th>
              </tr>
            </thead>

            <tbody>
  {visibleRows.map(({ employee, record }) => (
    <tr key={employee.id}>
      <td>
        <div className="attendance-employee-cell">
          {isManagementRole ? (
            <button
              type="button"
              className="panel-link"
              onClick={() => setSelectedEmployee(String(employee.id))}
            >
              <strong>{employee.fullName}</strong>
            </button>
          ) : (
            <strong>{employee.fullName}</strong>
          )}
          <span>{employee.employeeCode}</span>
          {record?.lateWarning && <span className="attendance-inactive">Late</span>}
          {record?.yellowFlag && <span className="attendance-inactive">Yellow</span>}
          {record?.redFlag && <span className="attendance-inactive">Red</span>}
          {record?.blueFlag && <span className="attendance-inactive">Blue</span>}
          {record?.selfieCaptured && <span className="attendance-inactive">Selfie</span>}
        </div>
      </td>

      <td>{formatDate(date)}</td>

      <td>
        {record?.checkInTime ? (
          <span className="attendance-time">{formatTime(record.checkInTime)}</span>
        ) : (
          "—"
        )}
      </td>

      <td>
        {record?.checkOutTime ? (
          <span className="attendance-time">{formatTime(record.checkOutTime)}</span>
        ) : record?.checkInTime ? (
          <span className="attendance-time">Still in</span>
        ) : (
          "—"
        )}
      </td>

      <td>
        {record?.checkInTime ? (
          <span className="attendance-work-duration">{workAndBreak(record).work}</span>
        ) : (
          "—"
        )}
      </td>

      <td>
        {record ? workAndBreak(record).breakTime : "-"}
      </td>

      <td>
        {record?.checkInTime ? (
          <span
            className={
              record.lateArrivalMinutes > 0
                ? "attendance-value-warning"
                : "attendance-value-normal"
            }
          >
            {record.lateArrivalMinutes > 0
              ? formatAsHours(record.lateArrivalMinutes)
              : "On time"}
          </span>
        ) : (
          <span className="attendance-value-normal">No check-in</span>
        )}
      </td>

      <td>
        {record ? (
          <span
            className={
              record.overtimeMinutes > 0
                ? "attendance-value-positive"
                : "attendance-value-normal"
            }
          >
            {record.overtimeMinutes > 0
              ? formatAsHours(record.overtimeMinutes)
              : "-"}
          </span>
        ) : (
          <span className="attendance-value-normal">-</span>
        )}
      </td>
    </tr>
  ))}

  {!loading && visibleRows.length === 0 && (
    <tr>
      <td colSpan={8}>
        <div className="attendance-empty">
          <div className="attendance-empty-icon">-</div>
          <strong>No active employees found</strong>
          <span>
            There are no employees matching the selected filter.
          </span>
        </div>
      </td>
    </tr>
  )}
</tbody>
          </table>
        </div>
      </section>

      <section className="panel">
        <div className="panel-header">
          <div>
            <p className="eyebrow">Last 30 days</p>
            <h3>{historyPerson ? `${historyPerson.fullName} · last 30 days` : "Last 30 days"}</h3>
            {historyEmployeeId ? (
              <HoursTotals records={history} now={currentTime} />
            ) : (
              <p>Choose one employee. Each person's today, month, and history stay separate.</p>
            )}
          </div>
        </div>
        <div className="employees-table-wrap month-history">
          <table className="employees-table">
            <thead>
              <tr>
                <th>Date</th>
                <th>Check in</th>
                <th>Check out</th>
                <th>Working hours</th>
                <th>Extra working hours</th>
                <th>Flags</th>
                <th>Deduction</th>
              </tr>
            </thead>
            <tbody>
              {historyEmployeeId ? monthDateKeys().slice().reverse().map((date) => {
                const row = history.find((item) => item.attendanceDate?.slice(0, 10) === date);
                const checkOut = shownCheckOut(row, currentTime);
                return (
                <tr key={date}>
                  <td>{formatDate(date)}</td>
                  <td>{row ? formatTime(row.checkInTime) : "—"}</td>
                  <td>{checkOut ? formatTime(checkOut) : row?.checkInTime ? "Still in" : "—"}</td>
                  <td>{row?.checkInTime ? `${formatAsHours(dayCountedMinutes(row, currentTime))} · ${isLunchBreak(row, currentTime) ? "On lunch" : row?.attendanceStatus === "IDLE" ? "Idle checkout" : dayIsComplete(row, currentTime) ? "Complete" : "Still in"}` : "No check-in"}</td>
                  <td>{row?.checkInTime ? formatAsHours(dayExtraMinutes(row, currentTime)) : "—"}</td>
                  <td>
                    {[
                      row?.attendanceStatus === "LUNCH" ? "On lunch" : "",
                      row?.attendanceStatus === "IDLE" ? "Idle checkout" : "",
                      row?.lateWarning ? "Late" : "",
                      row?.yellowFlag && row?.attendanceStatus !== "IDLE" ? "Inactive" : "",
                      row?.blueFlag ? "No check-out" : "",
                    ].filter(Boolean).join(", ") || "-"}
                  </td>
                  <td>{row?.deductedMinutes ? formatAsHours(row.deductedMinutes) : "-"}</td>
                </tr>
                );
              }) : (
                <tr>
                  <td colSpan={7}>Select an employee to see the last 30 days.</td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>

      {isManagementRole && (
        <section className="panel">
          <div className="panel-header">
            <div>
              <p className="eyebrow">Audit</p>
              <h3>Who changed attendance</h3>
              <p>Check-in, check-out, and flags are recorded with the person who made the change.</p>
            </div>
          </div>
          <div className="employees-table-wrap">
            <table className="employees-table">
              <thead>
                <tr>
                  <th>When</th>
                  <th>Who</th>
                  <th>Action</th>
                  <th>Detail</th>
                </tr>
              </thead>
              <tbody>
                {audit.map((entry) => (
                  <tr key={entry.id}>
                    <td>{formatTime(entry.createdAt)}</td>
                    <td>{entry.actorName}</td>
                    <td>{entry.action}</td>
                    <td>{entry.detail}</td>
                  </tr>
                ))}
                {audit.length === 0 && (
                  <tr>
                    <td colSpan={4}>No attendance changes recorded yet.</td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </section>
      )}
    </>
  );
}
