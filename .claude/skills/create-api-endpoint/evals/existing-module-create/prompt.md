---
tags: [skill-creator]
max_turns: 80
timeout_seconds: 1800
allowed_tools: [Read, Glob, Grep, Skill, Write, Edit, Bash]
---

Add an API to customer-service, controller CustomerController.
POST /api/v1/customers
Headers: Idempotency-Key (required), X-Correlation-Id (optional)
Request: {"firstName":"Asha","lastName":"Rao","email":"asha@example.com","dateOfBirth":"1990-04-12"}
201: {"id":"0b6f1c9e-6a0e-4a55-9a51-0d4a3f0f7a10","email":"asha@example.com","createdAt":"2026-01-01T10:00:00Z"}
400 validation error, 409 email already exists, 500 server error
