---
trigger: always_on
description: Enforce one focused GitHub Spec Kit folder per individual feature implementation / PR
---

# Spec Document Per Implementation

- Always create **one dedicated, focused GitHub Spec Kit folder** (`specs/00X-feature-name/`) for each individual feature implementation / branch / PR (for example: `specs/003-cart-page/`, `specs/004-address-management/`, `specs/005-checkout-flow/`, `specs/006-order-history-detail/`).
- **Never** group an entire multi-feature phase (multiple distinct pages, flows, or PRs) into a single spec folder.
- Maintain strict 1-to-1 mapping: **1 Feature Implementation = 1 Branch = 1 Spec Folder (`spec.md`, `plan.md`, `tasks.md`, and feature-scoped `contracts/`) = 1 PR**.
- Author the feature's spec documents before starting its implementation code.
