function resolveApiBase() {
  const host = typeof window === "undefined" ? "" : window.location.hostname;
  if (
    host === "hr.cyond.com"
    || host === "cyond.com"
    || host === "www.cyond.com"
    || host === "hr.gorle.com"
    || host === "gorle.com"
    || host === "www.gorle.com"
    || host === "hr.gorlegroup.com"
    || host === "gorlegroup.com"
    || host === "www.gorlegroup.com"
    || host === "localhost"
    || host === "127.0.0.1"
  ) {
    return "/api/v1";
  }
  return import.meta.env.VITE_API_BASE_URL
    || `${window.location.protocol}//${host}:8080/api/v1`;
}

export const API_BASE = resolveApiBase();

const SESSION_KEY = "nexushr_session_until";
export const WEBSITE_SESSION_MS = 12 * 60 * 60 * 1000;

export function beginWebsiteSession() {
  localStorage.setItem(SESSION_KEY, String(Date.now() + WEBSITE_SESSION_MS));
}

export function clearWebsiteSession() {
  localStorage.removeItem("nexushr_token");
  localStorage.removeItem("nexushr_user");
  localStorage.removeItem("nexushr_role");
  localStorage.removeItem("nexushr_dashboard_snapshot");
  localStorage.removeItem("nexushr_must_change_password");
  localStorage.removeItem("nexushr_profile_needed");
  localStorage.removeItem(SESSION_KEY);
}

export function websiteSessionActive() {
  const token = localStorage.getItem("nexushr_token");
  const until = Number(localStorage.getItem(SESSION_KEY) || "0");
  if (!token || !until || Date.now() >= until) {
    if (token || localStorage.getItem(SESSION_KEY)) {
      clearWebsiteSession();
    }
    return false;
  }
  return true;
}

export interface LoginResponse {
  accessToken: string;
  role: string;
  username: string;
  mustChangePassword?: boolean;
  profileCompleted?: boolean;
}

export interface DashboardSummary {
  totalEmployees: number;
  activeEmployees: number;
  pendingOnboarding: number;
  pendingOffboarding: number;
  attendanceEvents: number;
  leaveRequests: number;
  pendingLeaveRequests: number;
  payrollRecords: number;
  paidPayrollRecords: number;
}

export type EmployeeRole =
  | "SUPER_ADMIN"
  | "ADMIN"
  | "HR"
  | "MANAGER"
  | "EMPLOYEE";

export type EmployeeLifecycleStatus =
  | "PENDING_ONBOARDING"
  | "PENDING_APPROVAL"
  | "ACTIVE"
  | "OFFBOARDING"
  | "OFFBOARDED";

export interface EmployeeResponse {
  id: number;
  employeeCode: string;
  fullName: string;
  email: string;
  phone?: string;
  accountNumber?: string;
  roleType: EmployeeRole;
  department: string;
  designation: string;
  joiningDate: string;
  baseSalary: number;
  annualCtc?: number | null;
  active: boolean;
 gender?: "MALE" | "FEMALE" | "OTHER" | "PREFER_NOT_TO_SAY";
  lifecycleStatus: EmployeeLifecycleStatus;
  companyCode: string;
  companyName: string;
  siteVisitor?: boolean;
  reportingManagerId?: number | null;
  team?: string | null;
  hasProfilePhoto?: boolean;
}

export interface EmployeeRequest {
  employeeCode: string;
  fullName: string;
  email: string;
  phone?: string;
  accountNumber?: string;
  password: string;
  roleType: EmployeeRole;
  department: string;
  designation: string;
  joiningDate: string;
  baseSalary: number;
  annualCtc?: number;
  active: boolean;
  companyCode?: string;
  starterAccount?: boolean;
  reportingManagerId?: number;
  team?: string | null;
}

export interface EmployeeLifecycleRequest {
  changedBy?: string;
  comments?: string;
  designation?: string;
  department?: string;
  baseSalary?: number;
}

export interface EmployeeDocumentResponse {
  id: number;
  employeeId: number;
  documentName: string;
  documentType: string;
  documentUrl: string;
  uploadedBy: string;
  uploadedAt: string;
}

export interface EmployeeLifecycleHistory {
  id: number;
  employee: EmployeeResponse;
  fromStatus: EmployeeLifecycleStatus;
  toStatus: EmployeeLifecycleStatus;
  action: string;
  comments: string;
  changedBy: string;
  changedAt: string;
}

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const token = localStorage.getItem("nexushr_token");

  const headers = new Headers(options.headers);

  if (!(options.body instanceof FormData)) {
    headers.set("Content-Type", "application/json");
  }

  if (token) {
    headers.set("Authorization", `Bearer ${token}`);
  }

  let response: Response;
  try {
    response = await fetch(`${API_BASE}${path}`, {
      ...options,
      headers,
    });
  } catch {
    throw new Error("The server did not answer. Wait a moment and open the page again.");
  }

  if (!response.ok) {
    if (response.status === 401 && !path.startsWith("/employees/me")) {
      clearWebsiteSession();
    }

    let message = `API request failed: ${response.status}`;

    try {
      const errorBody = await response.json();

      if (typeof errorBody === "string" && errorBody.trim()) {
        message = errorBody;
      } else if (
        errorBody &&
        typeof errorBody === "object" &&
        typeof errorBody.message === "string" &&
        errorBody.message.trim()
      ) {
        message = errorBody.message;
      } else if (
        errorBody &&
        typeof errorBody === "object" &&
        typeof errorBody.error === "string" &&
        errorBody.error.trim()
      ) {
        message = errorBody.error;
      }
    } catch {
      // Keep the HTTP status message when the response has no JSON body.
    }

    throw new Error(message);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  return response.json();
}

export function setLoginPassword(email: string, currentPassword: string, newPassword: string) {
  return request<{ message: string }>("/auth/set-password", {
    method: "POST",
    body: JSON.stringify({ email, currentPassword, newPassword }),
  });
}

export function resetLoginPassword(email: string) {
  return request<{ message: string; email?: string; employeeCode?: string }>("/auth/reset-password", {
    method: "POST",
    body: JSON.stringify({ email }),
  });
}

export async function createPassword(
  email: string,
  password: string,
): Promise<{ message: string; email: string }> {
  const response = await fetch(`${API_BASE}/auth/create-password`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ email, password }),
  });

  if (!response.ok) {
    let message = "Could not create the password";
    try {
      const errorBody = await response.json();
      if (errorBody && typeof errorBody === "object") {
        const body = errorBody as { message?: string };
        if (typeof body.message === "string" && body.message.trim()) {
          message = body.message;
        } else if (response.status === 404) {
          message = "Password setup is not on the server yet. Wait for the update, then try again.";
        }
      }
    } catch {
      if (response.status === 404) {
        message = "Password setup is not on the server yet. Wait for the update, then try again.";
      }
    }
    throw new Error(message);
  }

  return response.json();
}

async function postLogin(username: string, password: string, site = false): Promise<Response> {
  const send = () => fetch(`${API_BASE}/auth/login`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      ...(site ? { "X-NexusHR-Client": "site" } : {}),
    },
    body: JSON.stringify({ username, password }),
  });
  try {
    return await send();
  } catch {
    await new Promise((resolve) => window.setTimeout(resolve, 1500));
    try {
      return await send();
    } catch {
      throw new Error("The server did not answer. Wait a moment and sign in again.");
    }
  }
}

export async function login(
  username: string,
  password: string,
  site = false,
): Promise<LoginResponse> {
  const response = await postLogin(username, password, site);

  if (!response.ok) {
    let message = response.status === 401
      ? "Username or password might be incorrect."
      : "Invalid username or password";
    try {
      const errorBody = await response.json() as { message?: string; error?: string };
      const detail = errorBody?.message || errorBody?.error;
      if (typeof detail === "string" && detail.trim()) {
        message = detail;
      }
    } catch {
      // Keep the fallback when the server sends an empty error.
    }
    throw new Error(message);
  }

  return response.json();
}

export interface RegisterRequest {
  fullName: string;
  email: string;
  password: string;
  phone?: string;
  companyCode?: string;
  employeeCode?: string;
}

export interface RegisterResponse {
  employeeCode: string;
  email: string;
  message: string;
}

export async function register(
  requestData: RegisterRequest,
): Promise<RegisterResponse> {
  let response: Response;
  try {
    response = await fetch(`${API_BASE}/auth/register`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
      },
      body: JSON.stringify(requestData),
    });
  } catch {
    throw new Error("The server did not answer. Wait a moment and create the profile again.");
  }

  if (!response.ok) {
    let message = `Registration failed: ${response.status}`;

    try {
      const errorBody = await response.json();

      if (
        errorBody &&
        typeof errorBody === "object" &&
        typeof errorBody.message === "string" &&
        errorBody.message.trim()
      ) {
        message = errorBody.message;
      }
    } catch {
      // Keep the HTTP status message when the response has no JSON body.
    }

    throw new Error(message);
  }

  return response.json();
}
export function getDashboardSummary() {
  return request<DashboardSummary>("/dashboard/summary");
}

export function getEmployees() {
  return request<EmployeeResponse[]>("/employees");
}

export type AttendanceStatusResponse = {
  status: string;
  checkedIn: boolean;
  checkedOut: boolean;
  message: string;
};

export function getMyAttendanceStatus() {
  return request<AttendanceStatusResponse>("/attendance/my-status");
}

export type AdminEmployeeRow = {
  id: number;
  employeeCode: string;
  fullName: string;
  email: string;
  role: string;
  designation?: string;
  department?: string;
  company: string;
  active: boolean;
  attendanceStatus: string;
  checkInTime?: string | null;
  checkOutTime?: string | null;
  checkoutReason?: string | null;
  siteVisitor?: boolean;
  blueFlag?: boolean;
  yellowFlag?: boolean;
  reportingManagerId?: number | null;
};

export type AdminOverview = {
  employees: number;
  active: number;
  inactiveAccounts: number;
  missingCheckIn: number;
  missingCheckOut: number;
  rows: AdminEmployeeRow[];
};

export function getAdminOverview() {
  return request<AdminOverview>("/admin/overview");
}

export function setEmployeeActive(id: number, active: boolean) {
  return request<{ id: number; active: boolean }>(
    `/admin/employees/${id}/active`,
    {
      method: "PATCH",
      body: JSON.stringify({ active }),
    },
  );
}

export function setSiteVisitor(id: number, siteVisitor: boolean) {
  return request<{ id: number; siteVisitor: boolean }>(
    `/admin/employees/${id}/site-visitor`,
    {
      method: "PATCH",
      body: JSON.stringify({ siteVisitor }),
    },
  );
}

export function setEmployeeRole(id: number, role: string) {
  return request<{ id: number; role: string }>(`/admin/employees/${id}/role`, {
    method: "PATCH",
    body: JSON.stringify({ role }),
  });
}

export function setReportingManager(id: number, managerId: number | null) {
  return request<{ id: number; reportingManagerId: number | string }>(
    `/admin/employees/${id}/reporting-manager`,
    {
      method: "PATCH",
      body: JSON.stringify({ managerId }),
    },
  );
}

export type CompanyHoliday = {
  id: number;
  holidayDate: string;
  name: string;
  companyCode?: string | null;
};

export function getHolidays(companyCode?: string) {
  const params = companyCode
    ? `?${new URLSearchParams({ companyCode }).toString()}`
    : "";
  return request<CompanyHoliday[]>(`/admin/holidays${params}`);
}

export function addHoliday(date: string, name: string, companyCode?: string) {
  return request<CompanyHoliday>("/admin/holidays", {
    method: "POST",
    body: JSON.stringify({ date, name, companyCode: companyCode || null }),
  });
}

export function updateHoliday(
  id: number,
  date: string,
  name: string,
  companyCode: string,
) {
  return request<CompanyHoliday>(`/admin/holidays/${id}`, {
    method: "PUT",
    body: JSON.stringify({ date, name, companyCode }),
  });
}

export function deleteHoliday(id: number) {
  return request<void>(`/admin/holidays/${id}`, { method: "DELETE" });
}

export function getCurrentEmployee() {
  return request<EmployeeResponse>("/employees/me");
}

export async function fetchEmployeePhoto(id: number): Promise<string | null> {
  const token = localStorage.getItem("nexushr_token");
  const response = await fetch(`${API_BASE}/employees/${id}/photo`, {
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  });
  if (!response.ok) {
    return null;
  }
  return URL.createObjectURL(await response.blob());
}

export async function deleteEmployeePhoto(id: number | "me") {
  const path = id === "me" ? "/employees/me/photo" : `/employees/${id}/photo`;
  return request<EmployeeResponse>(path, { method: "DELETE" });
}

export async function uploadEmployeePhoto(id: number | "me", file: File) {
  const token = localStorage.getItem("nexushr_token");
  const body = new FormData();
  body.append("file", file);
  const path = id === "me" ? "/employees/me/photo" : `/employees/${id}/photo`;
  const response = await fetch(`${API_BASE}${path}`, {
    method: "POST",
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body,
  });
  if (!response.ok) {
    let message = "Could not save the profile picture";
    try {
      const errorBody = await response.json();
      if (typeof errorBody?.message === "string" && errorBody.message.trim()) {
        message = errorBody.message;
      }
    } catch {
      // Keep the fallback message.
    }
    throw new Error(message);
  }
  return response.json() as Promise<EmployeeResponse>;
}

export function getEmployee(id: number) {
  return request<EmployeeResponse>(`/employees/${id}`);
}

export interface TeamMember {
  id: number;
  employeeCode: string;
  fullName: string;
  department: string;
  designation: string;
}

export function getMyTeam() {
  return request<TeamMember[]>("/employees/me/team");
}

export interface TeamAttendance {
  employeeId: number;
  checkInTime: string | null;
  checkOutTime: string | null;
  onLunch: boolean;
  checkoutReason?: string | null;
}

export function getTeamAttendanceToday() {
  return request<TeamAttendance[]>("/attendance/team-today");
}

export interface ManagerTeamReport {
  month: string;
  members: {
    id: number;
    code: string;
    name: string;
    department: string;
    designation: string;
    workedMinutes: number;
    overtimeMinutes: number;
    payrollStatus: string;
    attendance: {
      date: string;
      checkIn: string | null;
      checkOut: string | null;
      onLunch: boolean;
      workedMinutes: number;
      overtimeMinutes: number;
      blueFlag: boolean;
      yellowFlag: boolean;
      redFlag: boolean;
    }[];
    leave: {
      startDate: string;
      endDate: string;
      type: string | null;
      halfDay: boolean;
      status: string;
    }[];
  }[];
}

export function getManagerTeamReport(month: string) {
  return request<ManagerTeamReport>(`/manager/team-report?month=${encodeURIComponent(month)}`);
}

export function changeOwnPassword(password: string) {
  return request<EmployeeResponse>("/employees/me/password", {
    method: "POST",
    body: JSON.stringify({ password }),
  });
}

export function completeOwnProfile(fullName: string, phone: string, email: string) {
  return request<EmployeeResponse>("/employees/me/profile", {
    method: "POST",
    body: JSON.stringify({ fullName, phone, email }),
  });
}

export function resetOwnPassword() {
  return request<{ message: string }>(
    "/employees/me/reset-password",
    { method: "POST" },
  );
}

export function resetEmployeePassword(id: number) {
  return request<{ message: string }>(
    `/employees/${id}/reset-password`,
    { method: "POST" },
  );
}

export function createEmployee(employee: EmployeeRequest) {
  return request<EmployeeResponse>("/employees", {
    method: "POST",
    body: JSON.stringify(employee),
  });
}

export function updateEmployee(
  id: number,
  employee: EmployeeRequest,
) {
  return request<EmployeeResponse>(`/employees/${id}`, {
    method: "PUT",
    body: JSON.stringify(employee),
  });
}

export function deleteEmployee(id: number) {
  return request<void>(`/employees/${id}`, {
    method: "DELETE",
  });
}

export function submitOnboarding(
  id: number,
  requestData: EmployeeLifecycleRequest = {},
) {
  return request<EmployeeResponse>(
    `/employees/${id}/submit-onboarding`,
    {
      method: "POST",
      body: JSON.stringify(requestData),
    },
  );
}

export function approveEmployee(
  id: number,
  requestData: EmployeeLifecycleRequest = {},
) {
  return request<EmployeeResponse>(`/employees/${id}/approve`, {
    method: "POST",
    body: JSON.stringify(requestData),
  });
}

export function transferEmployee(
  id: number,
  requestData: EmployeeLifecycleRequest,
) {
  return request<EmployeeResponse>(`/employees/${id}/transfer`, {
    method: "POST",
    body: JSON.stringify(requestData),
  });
}

export function promoteEmployee(
  id: number,
  requestData: EmployeeLifecycleRequest,
) {
  return request<EmployeeResponse>(`/employees/${id}/promote`, {
    method: "POST",
    body: JSON.stringify(requestData),
  });
}

export function startOffboarding(
  id: number,
  requestData: EmployeeLifecycleRequest = {},
) {
  return request<EmployeeResponse>(
    `/employees/${id}/start-offboarding`,
    {
      method: "POST",
      body: JSON.stringify(requestData),
    },
  );
}

export function resignEmployee(
  id: number,
  requestData: EmployeeLifecycleRequest = {},
) {
  return request<EmployeeResponse>(`/employees/${id}/resign`, {
    method: "POST",
    body: JSON.stringify(requestData),
  });
}

export function completeOffboarding(
  id: number,
  requestData: EmployeeLifecycleRequest = {},
) {
  return request<EmployeeResponse>(
    `/employees/${id}/complete-offboarding`,
    {
      method: "POST",
      body: JSON.stringify(requestData),
    },
  );
}

export function getEmployeeLifecycleHistory(id: number) {
  return request<EmployeeLifecycleHistory[]>(
    `/employees/${id}/lifecycle-history`,
  );
}

export interface NotificationSendRequest {
  employeeId: number;
  title: string;
  message: string;
  notificationType: string;
  channel: string;
  recipientEmail?: string;
  recipientPhone?: string;
  scheduledAt?: string;
}

export function sendNotification(requestData: NotificationSendRequest) {
  return request("/notifications/send", {
    method: "POST",
    body: JSON.stringify(requestData),
  });
}
export function getEmployeeDocuments(employeeId: number) {
  return request<EmployeeDocumentResponse[]>(
    `/employees/${employeeId}/documents`,
  );
}

export interface Employee {
  id: number;
  employeeCode: string;
  fullName: string;
  email: string;
  roleType: string;
  department: string;
  designation: string;
  joiningDate: string;
  baseSalary: number;
  active: boolean;
}

export interface PerformanceReview {
  id?: number;
  employee?: Employee;
  score: number;
  feedback: string;
  reviewDate: string;
  reviewYear: number;
}

export interface PerformanceGoal {
  id?: number;
  employee?: Employee;
  title: string;
  description?: string;
  targetScore?: number;
  achievedScore?: number;
  completed?: boolean;
}

export interface PerformanceFeedback {
  id?: number;
  employee?: Employee;
  reviewer?: Employee;
  feedback?: string;
  comments?: string;
  rating?: number;
  createdAt?: string;
  submittedAt?: string;
}

export interface PerformanceScorecard {
  employeeId: number;
  reviewCount: number;

  // Real attendance/work-hours performance
  averageScore: number;
  performanceBasis?: string;
  attendancePeriod?: string;
  attendanceStartDate?: string;
  attendanceEndDate?: string;
  expectedWorkMinutes?: number;
  workedMinutes?: number;
  shortfallMinutes?: number;
  overtimeMinutes?: number;
  expectedWorkHours?: number;
  workedHours?: number;
  shortfallHours?: number;
  overtimeHours?: number;

  // Manual review statistics
  reviewAverageScore?: number;
  highestScore: number;
  lowestScore: number;
  latestScore: number;
  trend: string;
  reviews: PerformanceReview[];
}

export interface PerformanceDashboard {
  employeeId: number;
  scorecard: PerformanceScorecard;
  reviews: PerformanceReview[];
  goals: PerformanceGoal[];
  feedback: PerformanceFeedback[];
}

export interface PerformanceFeedbackRequest {
  employee: {
    id: number;
  };
  reviewer: {
    id: number;
  };
  rating: number;
  comments: string;
}

export async function createPerformanceFeedback(
  requestData: PerformanceFeedbackRequest,
): Promise<PerformanceFeedback> {
  return request<PerformanceFeedback>("/performance/feedback", {
    method: "POST",
    body: JSON.stringify(requestData),
  });
}

export async function getPerformanceDashboard(
  employeeId: number
): Promise<PerformanceDashboard> {
  return request<PerformanceDashboard>(
    `/performance/dashboard/${employeeId}`
  );
}

export type NotificationType =
  | "GENERAL"
  | "APPROVAL"
  | "REMINDER"
  | "ANNOUNCEMENT";

export type NotificationChannel =
  | "IN_APP"
  | "EMAIL"
  | "SMS"
  | "BOTH";

export type NotificationDeliveryStatus =
  | "PENDING"
  | "SENT"
  | "FAILED";

export interface NotificationResponse {
  id: number;
  employeeId: number;
  title: string;
  message: string;
  notificationType: NotificationType;
  channel: NotificationChannel;
  deliveryStatus: NotificationDeliveryStatus;
  recipientEmail?: string;
  recipientPhone?: string;
  read: boolean;
  sentAt?: string;
  failureReason?: string;
  scheduledAt?: string;
  createdAt?: string;
}

export function getEmployeeNotifications(employeeId: number) {
  return request<NotificationResponse[]>(
    `/notifications/employee/${employeeId}`,
  );
}

export function getUnreadEmployeeNotifications(employeeId: number) {
  return request<NotificationResponse[]>(
    `/notifications/employee/${employeeId}/unread`,
  );
}

export function deleteNotification(id: number) {
  return request<void>(`/notifications/${id}`, { method: "DELETE" });
}

export function markNotificationAsRead(id: number) {
  return request<NotificationResponse>(
    `/notifications/${id}/read`,
    {
      method: "PATCH",
    },
  );
}

export type PayrollStatus =
  | "GENERATED"
  | "PAID";

export interface PayrollRequest {
  employeeId: number;
  payMonth: string;
  ctc?: number;
  basicSalary?: number;
  hra?: number;
  bonus?: number;
  overtime?: number;
  pf?: number;
  esi?: number;
  pt?: number;
  tds?: number;
  leaveDeduction?: number;
  otherDeductions?: number;
  autoFromAttendance?: boolean;
}

export interface AttendanceImportRowError {
  rowNumber: number;
  employeeCode: string;
  message: string;
}

export interface AttendanceImportResponse {
  payMonth: string;
  totalRows: number;
  importedCount: number;
  updatedCount: number;
  skippedCount: number;
  errors: AttendanceImportRowError[];
}

export interface AttendanceMonthlyEmployeeSummary {
  employeeId: number;
  employeeCode: string;
  fullName: string;
  department: string;
  workedMinutes: number;
  expectedMinutes: number;
  shortfallMinutes: number;
  workedHours: number;
  expectedHours: number;
  shortfallHours: number;
}

export interface AttendanceMonthlySummaryResponse {
  payMonth: string;
  standardDailyMinutes: number;
  businessDays: number;
  cyondBusinessDays: number;
  gorleBusinessDays: number;
  totalEmployees: number;
  totalWorkedMinutes: number;
  totalExpectedMinutes: number;
  totalShortfallMinutes: number;
  employees: AttendanceMonthlyEmployeeSummary[];
}

export interface PayrollAutoComponentsResponse {
  employeeId: number;
  employeeCode: string;
  payMonth: string;
  monthlyCtc: number;
  businessDays: number;
  presentDays: number;
  actualWorkingDays: number;
  expectedWorkMinutes: number;
  workedMinutes: number;
  payableWorkedMinutes?: number;
  todayWorkedMinutes: number | null;
  paidLeaveMinutes: number;
  shortfallMinutes: number;
  overtimeMinutes: number;
  dailyEarnings: number;
  dailyWorkingHours: number;
  overtimeAmount: number;
  approvedCasualLeaveMinutes: number;
  leaveDeduction: number;
  unpaidLeaveMinutes: number;
  unpaidLeaveDeduction: number;
  monthlyPayable: number;
  attendancePenaltyMinutes: number;
  attendancePenaltyDeduction: number;
  lateFlagCount: number;
  yellowFlagCount: number;
  redFlagCount: number;
  attendancePenaltyDetails: {
    attendanceDate: string;
    lateWarning: boolean;
    yellowFlag: boolean;
    redFlag: boolean;
    deductedMinutes: number;
    penaltyNote: string | null;
  }[];
}

export interface PayrollEditRequest {
  basicSalary: number;
  hra: number;
  conveyance: number;
  medical: number;
  otherAllowance: number;
  bonus: number;
  pf: number;
  esi: number;
  pt: number;
  tds: number;
  leaveDeduction: number;
  otherDeductions: number;
}
export interface PayrollRecord {
  id: number;
  employee: EmployeeResponse;
  payMonth: string;
  basicSalary: number;
  hra: number;
  conveyance?: number;
  medical?: number;
  others?: number;
  earnedGross?: number;
  bonus: number;
  overtime: number;
  grossSalary: number;
  taxAmount: number;
  pf: number;
  esi?: number;
  pt?: number;
  ctc?: number;
  workedMinutes?: number;
  expectedWorkMinutes?: number;
  overtimeMinutes?: number;
  leaveDeduction: number;
  otherDeductions: number;
  deductions: number;
  netSalary: number;
  status: PayrollStatus;
}

export interface PayslipResponse {
  payrollId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  payMonth: string;
  companyCode: string;
  companyName: string;
  companyTagline: string;
  basicSalary: number;
  hra: number;
  bonus: number;
  overtime: number;
  grossSalary: number;
  taxAmount: number;
  pf: number;
  leaveDeduction: number;
  otherDeductions: number;
  deductions: number;
  netSalary: number;
  status: PayrollStatus;
  conveyance?: number;
  medical?: number;
  otherAllowance?: number;
  esi?: number;
  pt?: number;
  workedMinutes?: number;
  expectedWorkMinutes?: number;
}

export function getPayrollRecords() {
  return request<PayrollRecord[]>("/payroll");
}

export function getPayrollRecord(id: number) {
  return request<PayrollRecord>(`/payroll/${id}`);
}

export function getEmployeePayroll(employeeId: number) {
  return request<PayrollRecord[]>(
    `/payroll/employee/${employeeId}`,
  );
}

export function createPayroll(payroll: PayrollRequest) {
  return request<PayrollRecord>("/payroll", {
    method: "POST",
    body: JSON.stringify(payroll),
  });
}

export function updatePayroll(id: number, payload: PayrollEditRequest) {
  return request<PayrollRecord>(`/payroll/${id}`, {
    method: "POST",
    body: JSON.stringify(payload),
  });
}
export function getPayrollAutoComponents(
  employeeId: number,
  payMonth: string,
) {
  return request<PayrollAutoComponentsResponse>(
    `/payroll/auto-components?employeeId=${employeeId}&payMonth=${encodeURIComponent(payMonth)}`,
  );
}

export function getAttendanceMonthlySummary(payMonth: string) {
  return request<AttendanceMonthlySummaryResponse>(
    `/attendance/monthly-summary?payMonth=${encodeURIComponent(payMonth)}`,
  );
}

export function importAttendancePaste(payMonth: string, text: string) {
  return request<AttendanceImportResponse>("/attendance/import-paste", {
    method: "POST",
    body: JSON.stringify({ payMonth, text }),
  });
}

export function importAttendanceExcel(
  payMonth: string,
  file: File,
) {
  const body = new FormData();
  body.append("file", file);

  return request<AttendanceImportResponse>(
    `/attendance/import-excel?payMonth=${encodeURIComponent(payMonth)}`,
    {
      method: "POST",
      body,
    },
  );
}

export interface PayrollExcelImportEmployee {
  employeeCode: string;
  fullName: string;
  grossSalary: number;
  netSalary: number;
}

export interface PayrollExcelImportResponse {
  payMonth: string;
  imported: number;
  message: string;
  emailsSent?: number;
  emailsFailed?: number;
  emailErrors?: string[];
  employees?: PayrollExcelImportEmployee[];
}

export async function downloadSampleAttendance(): Promise<Blob> {
  const token = localStorage.getItem("nexushr_token");
  const headers = new Headers();
  if (token) {
    headers.set("Authorization", `Bearer ${token}`);
  }
  const response = await fetch(`${API_BASE}/payroll/sample-attendance`, {
    method: "GET",
    headers,
  });
  if (!response.ok) {
    throw new Error("Unable to download the sample attendance sheet.");
  }
  return response.blob();
}

/**
 * Builds the month's payroll from recorded check-in hours.
 * A spreadsheet is not required.
 */
export function generatePayrollFromAttendance(
  payMonth: string,
  companyCode: string,
) {
  const params = new URLSearchParams({ payMonth, companyCode });
  return request<{ payMonth: string; employees: number; message: string }>(
    `/payroll/generate-from-attendance?${params.toString()}`,
    { method: "POST" },
  );
}

export function importPayrollExcel(
  payMonth: string,
  file: File,
  email = false,
) {
  const body = new FormData();
  body.append("file", file);
  body.append("payMonth", payMonth);

  return request<PayrollExcelImportResponse>(
    `/payroll/import-excel?email=${email ? "true" : "false"}`,
    {
      method: "POST",
      body,
    },
  );
}

export function markPayrollPaid(id: number) {
  return request<PayrollRecord>(
    `/payroll/${id}/mark-paid`,
    {
      method: "POST",
    },
  );
}

export function getPayslip(id: number) {
  return request<PayslipResponse>(
    `/payroll/${id}/payslip`,
  );
}

export async function downloadPayslipPdf(id: number): Promise<Blob> {
  const token = localStorage.getItem("nexushr_token");

  const headers = new Headers();

  if (token) {
    headers.set("Authorization", `Bearer ${token}`);
  }

  const response = await fetch(
    `${API_BASE}/payroll/${id}/payslip/pdf`,
    {
      method: "GET",
      headers,
    },
  );

  if (!response.ok) {
    if (response.status === 401) {
      clearWebsiteSession();
    }

    throw new Error(
      `Unable to download payslip PDF: ${response.status}`,
    );
  }

  return response.blob();
}

export interface AiAttritionResponse {
  employeeId: number;
  attritionRisk: number;
  riskBand: string;
  recommendation: string;
}

export interface AiSkillGapResponse {
  employeeId: number;
  employeeName: string;
  department: string;
  designation: string;
  averagePerformance: number;
  goalCompletionRate: number;
  averageFeedbackRating: number;
  skillGaps: string[];
  priority: string;
}

export interface AiEngagementResponse {
  employeeId: number;
  employeeName: string;
  engagementScore: number;
  engagementLevel: string;
  attendanceScore: number;
  workTimeScore: number;
  performanceScore: number;
  feedbackScore: number;
  approvedLeaveRequests: number;
}

export interface AiRecommendationResponse {
  employeeId: number;
  employeeName: string;
  priority: string;
  attritionRisk: number;
  riskBand: string;
  engagement: AiEngagementResponse;
  skillGap: AiSkillGapResponse;
  actions: string[];
  aiRecommendation: string;
}

export interface AiEmployeeInsight {
  employeeId: number;
  employeeName: string;
  department: string;
  attritionRisk: number;
  riskBand: string;
  engagementScore: number;
}

export interface AiWorkforceDashboardResponse {
  totalEmployees: number;
  activeEmployees: number;
  inactiveEmployees: number;
  highAttritionRisk: number;
  mediumAttritionRisk: number;
  lowAttritionRisk: number;
  averageEngagementScore: number;
  departmentDistribution: Record<string, number>;
  employeeInsights: AiEmployeeInsight[];
  generatedAt: string;
}

export function getAiAttrition(employeeId: number) {
  return request<AiAttritionResponse>(
    `/ai/attrition/${employeeId}`,
  );
}

export function getAiSkillGap(employeeId: number) {
  return request<AiSkillGapResponse>(
    `/ai/skill-gap/${employeeId}`,
  );
}

export function getAiEngagement(employeeId: number) {
  return request<AiEngagementResponse>(
    `/ai/engagement/${employeeId}`,
  );
}

export function getAiRecommendations(employeeId: number) {
  return request<AiRecommendationResponse>(
    `/ai/recommendations/${employeeId}`,
  );
}
export function getAiWorkforceDashboard(companyCode?: string) {
  const query = companyCode ? `?companyCode=${encodeURIComponent(companyCode)}` : "";
  return request<AiWorkforceDashboardResponse>(
    `/ai/workforce-dashboard${query}`,
  );
}


export async function emailPayslip(id: number): Promise<string> {
  const token = localStorage.getItem("nexushr_token");

  const headers = new Headers();

  if (token) {
    headers.set("Authorization", `Bearer ${token}`);
  }

  const response = await fetch(
    `${API_BASE}/payroll/${id}/payslip/email`,
    {
      method: "POST",
      headers,
    },
  );

  if (!response.ok) {
    if (response.status === 401) {
      clearWebsiteSession();
    }

    const errorText = await response.text();

    throw new Error(
      errorText || `Unable to email payslip: ${response.status}`,
    );
  }

  return response.text();
}

export interface WorkingHoursSettings {
  companyCode: string;
  shiftStart: string;
  arrivalBufferEnd: string;
  dailyRequiredMinutes: number;
  flexibleLunch: boolean;
}

export function getWorkingHoursSettings(companyCode: string) {
  return request<WorkingHoursSettings>(
    `/working-hours-settings/${encodeURIComponent(companyCode)}`,
  );
}

export function updateWorkingHoursSettings(
  companyCode: string,
  settings: Omit<WorkingHoursSettings, "companyCode">,
) {
  return request<WorkingHoursSettings>(
    `/working-hours-settings/${encodeURIComponent(companyCode)}`,
    {
      method: "PUT",
      body: JSON.stringify(settings),
    },
  );
}

export interface EmployeeWorkingHoursSettings {
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  companyCode: string;
  shiftStart: string;
  arrivalBufferEnd: string;
  dailyRequiredMinutes: number;
  flexibleLunch: boolean;
  employeeOverride: boolean;
}

export function getEmployeeWorkingHoursSettings(employeeId: number) {
  return request<EmployeeWorkingHoursSettings>(
    `/working-hours-settings/employee/${employeeId}`,
  );
}

export function updateEmployeeWorkingHoursSettings(
  employeeId: number,
  settings: Omit<EmployeeWorkingHoursSettings,
    "employeeId" | "employeeCode" | "employeeName" |
    "companyCode" | "employeeOverride">,
) {
  return request<EmployeeWorkingHoursSettings>(
    `/working-hours-settings/employee/${employeeId}`,
    {
      method: "PUT",
      body: JSON.stringify(settings),
    },
  );
}

export function deleteEmployeeWorkingHoursSettings(employeeId: number) {
  return request<void>(
    `/working-hours-settings/employee/${employeeId}`,
    { method: "DELETE" },
  );
}

export interface CyondSiteEngineerDay {
  date: string;
  status?: string;
  actual_working_minutes: number;
  actual_working_hours: number;
  credited_working_minutes: number;
  credited_working_hours: number;
}

export interface CyondSiteEngineer {
  name: string;
  nexusEmployeeId: number;
  nexusEmployeeCode: string;
  nexusEmployeeName: string;
  days: CyondSiteEngineerDay[];
  monthlyActualWorkingMinutes: number;
  monthlyActualWorkingHours: number;
  monthlyCreditedWorkingMinutes: number;
  monthlyCreditedWorkingHours: number;
}

export interface CyondSiteEngineerAttendanceResponse {
  success: boolean;
  month: string;
  timezone: string;
  monthComplete: boolean;
  engineerCount: number;
  totalActualWorkingMinutes: number;
  totalActualWorkingHours: number;
  totalCreditedWorkingMinutes: number;
  totalCreditedWorkingHours: number;
  engineers: CyondSiteEngineer[];
}

export function getCyondSiteEngineerAttendance(month: string) {
  return request<CyondSiteEngineerAttendanceResponse>(
    `/cyond-site-engineer-attendance?month=${encodeURIComponent(month)}`,
  );
}