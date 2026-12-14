---
tags: [skill-creator]
max_turns: 80
timeout_seconds: 1800
allowed_tools: [Read, Glob, Grep, Skill, Write, Edit, Bash]
---

create api in new submodule payment-service, controller PaymentController. POST /api/v1/payments, header Idempotency-Key. body {"reference":"INV-1","amount":10.50,"currency":"AED"}. 201 returns id, amount, currency, createdAt. 400 bad input, 409 duplicate reference, 500
