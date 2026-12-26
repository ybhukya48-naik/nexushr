import { useCallback, useEffect, useState } from "react";
import {
  getWorkingHoursSettings,
  updateWorkingHoursSettings,
  type WorkingHoursSettings as Settings,
} from "../api";
import type { WorkspaceCompany } from "../utils/workspace";
import "./WorkingHoursSettings.css";

interface Props {
  companyCode: WorkspaceCompany;
  role: string;
}

export default function WorkingHoursSettings({
  companyCode,
  role,
}: Props) {
  const canEdit = ["HR", "ADMIN", "SUPER_ADMIN"].includes(role);

  const [settings, setSettings] = useState<Settings | null>(null);
  const [shiftStart, setShiftStart] = useState("09:30");
  const [arrivalBufferEnd, setArrivalBufferEnd] = useState("10:15");
  const [dailyRequiredMinutes, setDailyRequiredMinutes] = useState(540);
  const [flexibleLunch, setFlexibleLunch] = useState(true);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [success, setSuccess] = useState("");

  const loadSettings = useCallback(async () => {
    setLoading(true);
    setError("");
    setSuccess("");

    try {
      const result = await getWorkingHoursSettings(companyCode);
      setSettings(result);
      setShiftStart(result.shiftStart.slice(0, 5));
      setArrivalBufferEnd(result.arrivalBufferEnd.slice(0, 5));
      setDailyRequiredMinutes(result.dailyRequiredMinutes);
      setFlexibleLunch(result.flexibleLunch);
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Unable to load working hours settings.",
      );
    } finally {
      setLoading(false);
    }
  }, [companyCode]);

  useEffect(() => {
    void loadSettings();
  }, [loadSettings]);

  async function handleSave(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError("");
    setSuccess("");

    if (arrivalBufferEnd <= shiftStart) {
      setError("Arrival buffer end must be later than shift start.");
      return;
    }

    if (dailyRequiredMinutes < 1 || dailyRequiredMinutes > 1440) {
      setError("Daily duration must be between 1 and 1440 minutes.");
      return;
    }

    setSaving(true);

    try {
      const result = await updateWorkingHoursSettings(companyCode, {
        shiftStart,
        arrivalBufferEnd,
        dailyRequiredMinutes,
        flexibleLunch,
      });

      setSettings(result);
      setSuccess("Working hours settings saved successfully.");
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Unable to save working hours settings.",
      );
    } finally {
      setSaving(false);
    }
  }

  const companyName =
    companyCode === "GORLE" ? "Gorle Group" : "CYOND";

  return (
    <div className="working-hours-page">
      <div className="working-hours-heading">
        <div>
          <span className="working-hours-eyebrow">Company configuration</span>
          <h1>Working Hours Settings</h1>
          <p>
            Manage the daily working schedule for {companyName}.
          </p>
        </div>
        <span className="working-hours-company">{companyName}</span>
      </div>

      {loading ? (
        <div className="working-hours-card">Loading settings...</div>
      ) : error && !settings ? (
        <div className="working-hours-card">
          <div className="working-hours-error">{error}</div>
          <button type="button" onClick={() => void loadSettings()}>
            Retry
          </button>
        </div>
      ) : (
        <form className="working-hours-card" onSubmit={handleSave}>
          <div className="working-hours-card-heading">
            <div>
              <h2>Daily schedule</h2>
              <p>
                These settings apply to {companyName} only.
              </p>
            </div>
            <span className={canEdit ? "settings-editable" : "settings-readonly"}>
              {canEdit ? "Editable" : "View only"}
            </span>
          </div>

          <div className="working-hours-grid">
            <label>
              <span>Shift start time</span>
              <input
                type="time"
                value={shiftStart}
                onChange={(event) => setShiftStart(event.target.value)}
                disabled={!canEdit || saving}
                required
              />
              <small>Default: 09:30 AM</small>
            </label>

            <label>
              <span>Arrival buffer ends</span>
              <input
                type="time"
                value={arrivalBufferEnd}
                onChange={(event) => setArrivalBufferEnd(event.target.value)}
                disabled={!canEdit || saving}
                required
              />
              <small>Default: 10:15 AM</small>
            </label>

            <label>
              <span>Required daily duration (minutes)</span>
              <input
                type="number"
                min={1}
                max={1440}
                value={dailyRequiredMinutes}
                onChange={(event) =>
                  setDailyRequiredMinutes(Number(event.target.value))
                }
                disabled={!canEdit || saving}
                required
              />
              <small>
                {Math.floor(dailyRequiredMinutes / 60)} hours{" "}
                {dailyRequiredMinutes % 60} minutes
              </small>
            </label>
          </div>

          <div className="working-hours-lunch">
            <div>
              <strong>Flexible lunch</strong>
              <p>
                Lunch is included within the required daily attendance
                duration. It is not added as an extra hour.
              </p>
            </div>
            <label className="working-hours-toggle">
              <input
                type="checkbox"
                checked={flexibleLunch}
                onChange={(event) => setFlexibleLunch(event.target.checked)}
                disabled={!canEdit || saving}
              />
              <span>Enabled</span>
            </label>
          </div>

          <div className="working-hours-note">
            <strong>Attendance rule</strong>
            <p>
              Employees must check out manually. Completing the required
              daily duration does not automatically check out an employee.
            </p>
          </div>

          {error && <div className="working-hours-error">{error}</div>}
          {success && <div className="working-hours-success">{success}</div>}

          {canEdit && (
            <div className="working-hours-actions">
              <button type="submit" disabled={saving || !settings}>
                {saving ? "Saving..." : "Save settings"}
              </button>
            </div>
          )}
        </form>
      )}
    </div>
  );
}
