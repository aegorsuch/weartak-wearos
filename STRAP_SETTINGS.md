# WearTAK settings for STRAP

These settings are exposed through the watch UI, not app storage or IPC.
After saving a value, reopen its editor and read it back. Labels below are
English; other locales use localized labels.

| Configure field | Watch navigation and units |
| --- | --- |
| Battery thresholds | Settings > Alert Prefs > Battery Alerts. Tap the label to edit percentages; use the switch to enable alerts. Warning must exceed alert. |
| Pressure and immersion | Settings > Alert Prefs > Environment Alerts. Tap each pressure label to edit hPa; immersion is a switch. Environmental alerts must be enabled to change immersion. |
| Exertion and heart rate | Settings > Alert Prefs > Physiology Alerts > Exertion Alerts or Heart Rate Alerts. Exertion thresholds are percentages; heart-rate thresholds are bpm. Duration editors display their units. |
| Passivity | Settings > Alert Prefs > Physiology Alerts > Passivity Alert. Tap the label to set warning and alert times in minutes, measured from the start of inactivity; use the switch to enable monitoring. Defaults are 1 and 3 minutes. Warning must precede alert. |
| SMS alert destinations | Settings > Alert Prefs > Alert over SMS. Tap the label to add, edit or remove recipients; the switch controls SMS alerts. |
| Dynamic reporting | Settings > Callsign and Device Prefs > Reporting. Dynamic mode selects separate stationary, on-foot, vehicle and while-alerting intervals. Constant mode has its own interval. |

Managed configuration can override user settings. Reporting controls may be
locked while a paired phone manages the watch. Editing thresholds does not
automatically enable their monitoring services or device permissions.
