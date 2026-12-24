import { API_BASE, clearWebsiteSession, type EmployeeResponse } from "./api";
export interface AttendanceRecord {
  id: number;
  employee: EmployeeResponse;
  attendanceDate: string;
  checkInTime?: string;
  checkOutTime?: string;
  checkoutReason?: string | null;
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


export function checkoutReasonLabel(reason?: string | null): string {
  switch (reason) {
    case "MANUAL": return "Manual checkout";
    case "AUTOMATIC_DESKTOP_IDLE": return "Automatic checkout — Desktop idle";
    case "AUTOMATIC_HEARTBEAT_EXPIRED": return "Automatic checkout — Heartbeat expired";
    case "AUTOMATIC_SCHEDULED_LOGOUT": return "Automatic checkout — Scheduled logout";
    default: return reason || "—";
  }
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
