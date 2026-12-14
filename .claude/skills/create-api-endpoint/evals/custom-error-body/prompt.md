---
tags: [skill-creator]
max_turns: 80
timeout_seconds: 1800
allowed_tools: [Read, Glob, Grep, Skill, Write, Edit, Bash]
---

In customer-service add GET /api/v1/customers/{customerId} to CustomerController.
200: {"id":"uuid","email":"a@b.com","status":"ACTIVE"}
400 and 500 both return {"errorCode":"CUST-001","errorMessage":"...","traceId":"..."}
