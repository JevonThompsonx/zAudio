# Security

## Data & Privacy

zAudio does not collect any data. There are no analytics and no telemetry.

Everything stays between your device and your own servers:

- Server URL and authentication tokens are stored locally on your device
- Downloads and cached content are stored locally on your device
- An AI server and zMedia are contacted only when you set them up. Their keys are in the phone's secure storage
- "Phone only" under AI and servers stops everything that would be sent to the AI server
- Downloading a model fetches a file from huggingface.co, which sees your IP address like any website. Nothing about you or your library is sent
- No data is ever sent to the developer

## Security-Relevant Settings

- **Trust all certificates** (Settings > Advanced) disables TLS certificate validation for self-signed servers. When enabled, the connection is no longer protected against man-in-the-middle attacks; only enable it for a server you control.
- Two-factor/SSO credentials are not stored by zAudio; only the server-issued access/refresh tokens are persisted.

## Reporting a Vulnerability

If you find a security issue, open a [GitHub issue](https://github.com/JevonThompsonx/zAudio/issues/new) with redacted logs before sharing.
