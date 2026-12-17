# GitLab OAuth migration plan

Keep **Sign in with GitLab** as the primary route on gitlab.com. YourStar currently uses a public OAuth application and the device flow with the broad `api` scope. Self-hosted instances use pasted tokens because each instance would require its own OAuth application.

GitLab's fine-grained OAuth beta targets first-party apps, and support for third-party applications is tracked separately. GitLab has an upstream test for issuing a granular token to a public client through the device flow. Availability for YourStar's registration on gitlab.com still needs verification. [Beta scope](https://gitlab.com/gitlab-org/gitlab/-/work_items/605306) · [Rollout](https://gitlab.com/gitlab-org/gitlab/-/work_items/634867) · [Third-party support](https://gitlab.com/gitlab-org/gitlab/-/work_items/605308) · [Device-flow test](https://gitlab.com/gitlab-org/gitlab/-/blob/master/spec/requests/oauth/flows/device_grant_spec.rb#L268)

## Permissions to check

| YourStar operation | GitLab REST endpoint | Permission and boundary |
| --- | --- | --- |
| Identify the signed-in user | `GET /user` | `User: Read` at the user boundary |
| Sync existing stars | `GET /projects?starred=true` | `Project: Read` at the user boundary |
| Read project details and check whether the account starred a project | `GET /projects/:id`, `GET /projects/:id/starrers` | `Project: Read` at the project boundary. GitLab lists public-access exceptions for these reads. |
| Add or remove a star | `POST /projects/:id/star`, `POST /projects/:id/unstar` | `Project: Update` at the project boundary |

The permission catalog groups star and unstar with other project updates. The token can exercise the granted operations only where its owner's permissions also allow them. Fine-grained personal access tokens use these permissions and became generally available in GitLab 19.2 after a beta in 18.10. Their project coverage limits where they can star. [Fine-grained personal access tokens](https://docs.gitlab.com/auth/tokens/fine_grained_access_tokens/) · [REST permission catalog](https://docs.gitlab.com/auth/tokens/fine_grained_access_tokens_rest/)

## Pilot and rollout

1. Once GitLab.com supports granular scopes for third-party applications, register a separate public device-flow client for the pilot and configure the permissions above.
2. Authorize the pilot client with a test account. Check that the consent screen lists the intended grants, the device flow returns a `granular` token, and refresh preserves the grant.
3. Exercise account lookup, project details, per-project star detection, and paginated star sync. Use an initially unstarred public project outside the account's memberships to verify that the token can star it, that sync finds it, and that unstar removes it. If the project boundary prevents starring unrelated public projects, keep the current sign-in flow and track the missing GitLab capability.
4. After the pilot passes, update the sign-in flow and permission help. Offer existing users reauthorization and verify the replacement grant before saving it. Require explicit consent for any fallback to the broader `api` scope.
