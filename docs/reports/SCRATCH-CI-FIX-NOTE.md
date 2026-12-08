# CI trigger fix — Step 2 (verify byte-exact after apply)

The `.github/workflows/android.yml` and `.github/workflows/e2e-device.yml` files
need `feat/step-1-navigation-back-stack` added to their `pull_request.branches`
lists so GitHub Actions runs on PR #8 (which targets that base branch).

```yaml
  pull_request:
    branches: [ "main", "master", "feat/step-1-navigation-back-stack" ]
```

This scratch note is safe to delete once the change is applied.
