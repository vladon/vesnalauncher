# Search integrations

Calendar is the only implemented account-content integration. It reads upcoming events from the current Android profile's `CalendarContract` provider after the user connects it and grants Android Calendar permission. Search results and the settings preview stay in memory; disconnect clears the launcher connection marker and current results. Revoking the Android permission remains a system-settings action.

The following services are explicitly unavailable in this build. The status screen names the blocker instead of presenting a non-working connect/search control:

| Service | Required work before an integration can be enabled |
| --- | --- |
| Spotify | Register a Spotify application/client ID, implement user authorization (PKCE or a server-backed flow), and request only the scopes needed for the intended library/recently-played data. [Authorization](https://developer.spotify.com/documentation/web-api/concepts/authorization) |
| Deezer | Obtain an application ID and accept the API terms with a Deezer account; the official API documentation requires login. [API documentation](https://developers.deezer.com/api) · [Getting started](https://developers.deezer.com/guidelines/getting_started) |
| Twitch | Register a Twitch application and implement user OAuth with token validation and the minimum required user scopes. [Authentication](https://dev.twitch.tv/docs/authentication/) |
| Slack | Register a Slack application, configure an HTTPS redirect, implement OAuth v2/code exchange without embedding the client secret in the app, and request workspace-approved scopes. [OAuth v2](https://api.slack.com/authentication/oauth-v2) |
| Discord | Register an application and request explicit user OAuth consent. The intended supported scope is server listing (`guilds`); server channel/message indexing is not part of this integration. [OAuth2](https://discord.com/developers/docs/topics/oauth2) |

No provider credentials, user accounts, or service-side tokens are bundled. No network permission or background sync is required for the local Calendar integration. Any future network-based provider must be off by default, independently consented, least-privilege, revocable, and covered by the product privacy policy before release.
