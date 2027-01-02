---
name: project-goals
description: CréneauLibre success metrics and targets, plus the locks tested before every merge. Read to judge a PR or a prototype.
---

# Project goals

## Locks tested before every merge

| Lock | Enforced by |
| --- | --- |
| 0 double bookings | `SlotClaimServiceTest#onlyOneOfManyConcurrentPatientsWins`, `#theSameTokenClickedConcurrentlyWinsOnce`, `SlotOptimisticLockTest#rejectsAnUpdateBasedOnAStaleVersion`, `WaitlistCancelConcurrencyTest#cancellingAnEntryWhileItsOfferIsClaimedIsAtomic` / CI jobs `backend` (H2) and `backend-mysql` (MySQL 8) |
| 0 messages without consent | `ConsentNotificationGuardTest` (all methods), `ConsentTextsSyncTest#theFrontendDisplaysTheTextsOfTheBackend` / CI jobs `backend` and `backend-mysql` |
| 0 messages after an opt-out (STOP or unsubscribe) | `ConsentNotificationGuardTest` (all methods), `TwilioWebhookApiTest`, `PublicUnsubscribeApiTest`, `ContactNormalizerTest`, `OptOutRaceTest`, `ContactLockTest`, `ContactSendLocksTest`, `StopUnderSaturationTest`, `OptOutDeadlineTest`, `OptOutWaitTest`, `StopDuringSendingsTest`, `OptOutInboxTest` / CI jobs `backend` and `backend-mysql` |
| 0 cross-clinic data leaks | `CrossClinicIsolationGuardTest` (all methods) / CI jobs `backend` and `backend-mysql` |
| 0 patient data in technical logs | `NoPatientPiiInLogsGuardTest#theLifeOfAnOfferLogsNoPatientData`, `#aDemoLogsNoPatientData` / CI jobs `backend` and `backend-mysql` |

The full list of tests per rule is in `design-principles`. The CI job `guards` keeps these tests from being disabled.

## Primary metric

**Filled slots per clinic per month.** At $29 CAD/month, 1 or 2 recovered slots pay for the subscription.

## Initial targets (to be calibrated)

- 40% of slots cancelled >= 2 hours in advance, with at least one eligible patient, are filled.
- 95% of SMS delivered in < 30 seconds (measured: `smsLatency.under30sPct` of `GET /api/admin/stats`, over the SMS with a final status).
- First paying clinic no later than 2027-03-31.
- Clinic onboarding <= 2 minutes.
