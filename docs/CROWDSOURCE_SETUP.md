# Inside the Bus - Crowdsourced Live Tracking Setup

This document explains how to configure the optional "Inside the Bus" crowdsourced live tracking feature.

## Overview

The feature lets users anonymously share their live location as a crowdsourced bus ping on the Bengaluru Bus Map. It supports two tracking modes:

1. **GPS (High Accuracy)** — Uses Android GPS / Fused Location Provider
2. **Cell Tower (Low Battery / Works Indoors)** — Uses `TelephonyManager.getAllCellInfo()` to read the serving cell tower, then resolves it via OpenCellId

## Privacy

- Location sharing is **strictly opt-in** — the user must tap "Start Sharing Bus Location"
- **Anonymous** — a random ephemeral session UUID is rotated per trip; no PII or device IDs are transmitted
- A **persistent foreground notification** is shown while sharing, with a one-tap "Stop Sharing" action
- No Google Location History or any non-consensual user data is ever accessed

## Configuration

All configuration is done via `local.properties` (not committed to git) and GitHub Actions secrets. Nothing is hardcoded.

### 1. `local.properties`

Create `local.properties` in the project root:

```properties
sdk.dir=C:/Users/<you>/AppData/Local/Android/Sdk
opencellidApiKey=YOUR_OPENCELLID_API_KEY
crowdBackendUrl=https://<your-project>.firebaseio.com/live_buses
```

| Property | Required | Description |
|----------|----------|-------------|
| `opencellidApiKey` | No | OpenCellId API key for cell tower geolocation. If unset, Cell Tower mode degrades gracefully (falls back to GPS or shows a status message). |
| `crowdBackendUrl` | No | Firebase Realtime Database URL for syncing bus pings. If unset, live sync is disabled and a setup banner is shown. |

### 2. OpenCellId API Key

Sign up at https://opencellid.org/ and get an API key. The free tier allows a limited number of daily lookups. The app caches cell tower lookups in memory and on disk to minimize API calls.

### 3. Firebase Realtime Database

Create a Firebase project and Realtime Database instance. Set `crowdBackendUrl` to your database URL (e.g. `https://<project>.firebaseio.com/live_buses`).

### 4. GitHub Actions Secrets

For CI builds that need the API keys, add these as repository secrets:

- `OPENCELLID_API_KEY` — your OpenCellId API key
- `CROWD_BACKEND_URL` — your Firebase RTDB URL

The CI workflow can write these into `local.properties` before building.

## Firebase Realtime Database Security Rules

Example rules for `/live_buses`:

```json
{
  "rules": {
    "live_buses": {
      ".indexOn": ["updatedAtEpochMs"],
      "$sessionId": {
        ".write": "true",
        ".read": true,
        "routeNo": { ".validate": "newData.child('routeNo').isString() && newData.child('routeNo').val().length > 0 && newData.child('routeNo').val().length <= 20" },
        "direction": { ".validate": "newData.child('direction').isString() || newData.child('direction').val() == null" },
        "lat": { ".validate": "newData.child('lat').isNumber() && newData.child('lat').val() >= -90 && newData.child('lat').val() <= 90" },
        "lng": { ".validate": "newData.child('lng').isNumber() && newData.child('lng').val() >= -180 && newData.child('lng').val() <= 180" },
        "accuracyMeters": { ".validate": "newData.child('accuracyMeters').isNumber() && newData.child('accuracyMeters').val() > 0" },
        "source": { ".validate": "newData.child('source').isString() && (newData.child('source').val() == 'GPS' || newData.child('source').val() == 'CELL_TOWER')" },
        "updatedAtEpochMs": { ".validate": "newData.child('updatedAtEpochMs').isNumber() && newData.child('updatedAtEpochMs').val() > 0" },
        ".validate": "newData.child('updatedAtEpochMs').val() > now - 300000"
      }
    }
  }
}
```

The `updatedAtEpochMs` validation enforces a 5-minute TTL — pings older than 5 minutes are rejected by the server and filtered by the client.

## How It Works

1. User taps "Inside the Bus" in the layer menu
2. User enters route number, optional direction, and selects GPS or Cell Tower mode
3. User taps "Start Sharing Bus Location" — a foreground service starts with a persistent notification
4. The service sends location pings every ~18 seconds to the configured backend
5. Other users see the bus as a marker on the live map with route number, source badge ("GPS" / "Cell Tower"), and "Updated X sec ago"
6. User taps "Stop Sharing" to end the session

## Disabling

If `crowdBackendUrl` is not set, the `FirebaseRtdbBusRepository` reports `isConfigured = false` and the service gracefully disables live sync. The UI still works but pings are not uploaded or fetched.

If `opencellidApiKey` is not set, Cell Tower mode falls back gracefully — the user sees a status message and can switch to GPS mode.
