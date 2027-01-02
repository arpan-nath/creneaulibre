---
name: design-principles
description: CréneauLibre decision principles, untouchable rules and the actions that need Arpan's green light. Read before any product or technical choice, and when a lead agent splits the work.
---

# Design principles

Priorities, in order: **reliability > 2-minute clinic onboarding > sales**.

"Enforced by" names the test that fails if the rule is broken. Unless stated otherwise, backend tests run in the CI jobs `backend` (H2), `backend-mysql` (MySQL 8) and `backend-mysql-97` (MySQL 9.7.4, as in production).

## Untouchable rules

### 1. A slot is never given to two patients

Database locks (`SlotRepository#findByIdForUpdate`, `PESSIMISTIC_WRITE`) plus a version column. Enforced by:

- `SlotClaimServiceTest#onlyOneOfManyConcurrentPatientsWins`, `#theSameTokenClickedConcurrentlyWinsOnce`, `#claimsOnTwoSlotsSharingTheirPatientsDoNotDeadlock`, `#rejectsASecondClaimAndKeepsTheFirst`
- `SlotOptimisticLockTest#rejectsAnUpdateBasedOnAStaleVersion`
- `SlotCancelConcurrencyTest#theSameSlotCancelledConcurrentlyCreatesItsOffersOnce`, `#aPatientIsNotOfferedTwoSlotsCancelledConcurrently`
- `WaitlistCancelConcurrencyTest#cancellingAnEntryWhileItsOfferIsClaimedIsAtomic`, `#anOfferCreatedWhileTheEntryIsBeingCancelledIsExpiredToo`
- `OfferExpirationServiceTest#runsConcurrentlyWithClaimsAndCancellations`

`Phase3ConcurrencyTest` covers invitations, calendar imports and feed tokens, not slot claims.

### 2. No message without proven consent, nor after an opt-out (STOP or unsubscribe)

`ConsentGatedNotificationSender` is the only way to the providers, and checks the consent and the opt-outs again right before each message. Enforced by:

- **Sending**: `ConsentNotificationGuardTest`, on the requests that the providers receive:
  - `#theGateIsTheOnlyWayToTheProviders`, `#theGateRefusesAChannelWithoutConsentOrOptedOut`, `#theGateRefusesWhatItCannotCheck`;
  - `#aCancellationOnlyNotifiesTheConsentingChannels`, `#theFollowingWavesOnlyNotifyTheConsentingChannels`;
  - `#anOptOutAppliesToTheMessagesAlreadyQueued`, `#aStopBlocksTheSmsOfAllTheClinics`, `#unsubscribingFromOneClinicDoesNotStopTheEmailsOfAnother`;
  - an opt-out that arrives during a sending, which holds the lock of the contact until the provider has answered: `OptOutRaceTest#anOptOutIsNotAppliedBeforeTheEndOfTheCall`, `#anOptOutCommittedBeforeTheCheckPreventsTheSending`, `#nothingLeavesAfterAnOptOutThatWasBeingCommitted`, `#aStopReceivedBetweenTheConsentAndTheDispatchPreventsTheSending`, `#anUnsubscriptionReceivedDuringTheCheckPreventsTheSending`, `#anOptOutReceivedRightBeforeTheCallPreventsTheSending`;
  - an opt-out is received at once, without any lock, in `inbound_opt_outs`, which the gate reads under the lock of the contact until right before the call: `StopDuringSendingsTest` (200 in less than 1 second while messages follow each other, and none after it), `ContactLockTest#receivingAnOptOutWaitsForNobody`;
  - it is then applied to the entries by `OptOutInboxJob`, in the order of reception, without any limit of attempts, and deleted: `OptOutInboxTest`, `OptOutInboxSchedulingTest`;
  - the lock that excludes them, and its order with the locks of the claims: `ContactLockTest`, `ContactSendLocksTest`;
  - at each retry: `NotificationRetryTest#nothingIsSentAgainOnceItIsNoLongerWanted`, `#anOptOutOnlyCancelsItsChannel`.
- **A late `START` never cancels a later opt-out**: `OptOutInboxTest#aStartReceivedBeforeTheLastOptOutDoesNotCancelIt`, `#aStartReceivedBetweenTwoStopsDoesNotCancelTheSecondOne`, `#anOptOutKnownInSecondsOnlyNeedsALaterSecond`, `#aStartOfTheSameMicrosecondDoesNotCancelAnAppliedOptOut`, `#aStartOfTheSameMicrosecondDoesNotCancelAPendingOptOut`. Nothing cancels an unsubscription by email: `#aStartNeverCancelsAnUnsubscription`.
- **STOP by SMS**, for all the clinics: `TwilioWebhookApiTest#anOptOutKeywordAppliesToTheNumberInAllTheClinics`, `#theOptOutTypeStopOptsOutWhateverTheText`, `#refusesAnUnsignedOrTamperedRequest`. Attributed to the clinic whose SMS the patient received: `ConsentNotificationGuardTest#aStopIsNotAttributedToAClinicWhoseSmsFailed`, `#aStopReceivedDuringTheCallIsAttributedToItsClinic`.
- **A `STOP` or an unsubscription is not lost when the database has no free connection**, or is reported (`STOP_NOT_RECORDED`, `UNSUBSCRIBE_NOT_RECORDED`), within 13 seconds in all: `StopUnderSaturationTest`, `OptOutRetryTest`, `OptOutDeadlineTest`, `OptOutWaitTest`.
- **Unsubscribe link in emails**, for the clinic of the link: `PublicUnsubscribeApiTest#onlyUnsubscribesTheEmailFromTheClinicOfTheLink`, `#laterEntriesInheritTheUnsubscriptionInTheSameClinicOnly`, `#readingTheLinkChangesNothing`.
- **Same contact, whatever the spelling**: `ContactNormalizerTest#normalizesPhonesToE164`, `#normalizesEmails`, `#rejectsInvalidEmails`, `#rejectsAnythingElse`.
- **Consent texts**, identical in the backend and the frontend: `ConsentTextsSyncTest#theFrontendDisplaysTheTextsOfTheBackend`.
- **Consent recorded**: public form, `PublicWaitlistApiTest#requiresAnExplicitConsent`, `#recordsWhenThePatientConsented`; patient added by a clinic, `WaitlistConsentApiTest#refusesAContactWithoutAnAttestation`, `#recordsWhoAttestedTheConsentAndWhen`.

### 3. A clinic never sees another clinic's data, and no patient data appears in technical logs or in the demo

- **Clinic isolation**, enforced by `CrossClinicIsolationGuardTest`. It discovers every route under `/api/clinics/{clinicId}`, including new ones:
  - `#anotherClinicIsRefusedOnThePathOfTheVictim`: another clinic's path, as OWNER and as STAFF;
  - `#theIdsOfTheVictimAreRefusedOnThePathOfAnotherClinic`: own path, but another clinic's ids;
  - `#theSameRequestIsAcceptedFromTheVictimItself`: control, proves that the ids and the body are valid;
  - `#discoversTheRoutesOfAClinic`.
  - Messages: `NotificationRetryTest#neverSendsAcrossClinics`.
  - Outside that path, the audit log: `AuditLogApiTest#neverShowsTheLogsOfAnotherClinic`.
- **Technical logs**, enforced by `NoPatientPiiInLogsGuardTest#theLifeOfAnOfferLogsNoPatientData` and `#aDemoLogsNoPatientData` (names, phones, emails, offer tokens), and for the retries and the ops alerts `#theRetriesLogNoPatientData`, `#aFailedRetryTaskLogsNoPatientData`, `#aFailedOpsAlertLogsNoPatientDataNorAdministrator`. `#aFailedOptOutTaskLogsNoPatientData`, `#aRequestThatCannotBeAppliedLogsNoPatientData` for the opt-outs. `inbound_opt_outs` is the only table of the sendings that holds a contact (`contact_key`): never logged, and deleted as soon as the opt-out is applied, or after 24 hours if that deletion failed (`OptOutInboxTest#aRequestIsDeletedAsSoonAsItIsApplied`, `#whatCouldNotBeDeletedIsPurgedAfterTheRetention`). The outbox holds no patient data, and the locks of the contacts nothing that comes from a contact, not even a hash: `SchemaMigrationTest#v9AddsTheOutboxWithoutAnyPatientData`, `#v9AddsTheContactLocksWithNoOtherColumnThanTheStripe`, `ContactLockTest#neitherTheMessagesNorTheOptOutsChangeTheRows`. Providers and their failures: `NativeProvidersTest`, `NotificationSenderTest#theLogSenderLogsTheChannelWithoutAnyPatientData`.
- **Demo**: every demo is a separate clinic with fictitious patients, and sends nothing. Enforced by `DemoApiTest#eachCallCreatesAnIsolatedClinic`, `#seedsFiveWaitingPatientsWhoConsented`, `DemoClinicSeederTest#anIdAlreadyTakenLeavesNothingBehind`, `DemoClinicCleanupServiceTest#keepsEveryOtherClinicUntouched`, `CancelNotificationTest#aDemoClinicCreatesOffersWithoutSendingAnything`.

### 4. No offer once the slot is claimed, late patients are clearly informed, all eligible patients are notified at the same time

- **No offer after the claim**, enforced by `Rule4OfferFairnessGuardTest#nothingIsOfferedOnceTheSlotIsClaimed`, `OfferWaveTest#aConcurrentClaimPreventsAnyWave`, `OfferWaveTest#noWaveUnlessTheSlotIsOpen`. A message still queued at the claim is cancelled: `NotificationRetryTest#nothingIsSentIfItIsNoLongerWanted`, `#nothingIsSentAgainOnceItIsNoLongerWanted`, including when the claim is committed while the message waits for another one to the same contact: `NotificationDispatchTest#nothingLeavesIfTheOfferEndsWhileWaitingForTheContact`.
- **A claim never waits for a message**: `ClaimDuringSlowSendTest#aClaimIsCommittedInLessThanASecondWhileTwilioIsSlow`, `ContactLockTest#aSendingOnlyHoldsTheLockOfItsContact`, `#aClaimNeverWaitsForTheLockOfAContact`.
- **Late patients**: `409 SLOT_ALREADY_CLAIMED` with a clear message, and the offer shown as `SUPERSEDED`. Enforced by `PublicOfferApiTest#theFirstClaimWinsAndTheOthersAreTold`, `#claimRefusalsFollowTheContractPriority`, `SlotClaimServiceTest#anExpiredOfferOnAClaimedSlotIsAlreadyClaimed`; screen in `ClaimOffer.test.tsx` (CI job `frontend`).
- **Everyone at once**: a cancellation notifies all the eligible patients, with the same deadline and no size limit. Enforced by `Rule4OfferFairnessGuardTest#aCancellationNotifiesAllTheEligiblePatientsTogether`, `ClinicApiTest#cancelOffersTheSlotToWaitingPatientsOfTheSameClinicAndService`.

How it works today, not to be overstated:

- Follow-up waves are limited. Once every offer of an open slot has expired, patients who were never offered it (they joined or became available since) are notified `OFFER_WAVE_SIZE` at a time (3 by default), first come first served: `OfferWaveTest#wavesFollowEachOtherUntilNobodyIsLeft`.
- Messages leave after the commit. The offer, the slot and the clinic are checked again right before the call, but nothing stops a claim meanwhile, on purpose: one committed during the call to the provider can still cross a message. No test covers this. An opt-out does not wait for a message either: one recorded in the very instant between the last look at `inbound_opt_outs` and the call, or during the call, crosses it too. Every later message is refused.

## No silent failures

Every delivery has a status visible to the clinic, with a retry and then an alert on failure.

- **Retry, then alert (Loop 2, done)**, enforced by:
  - Nothing lost on a restart: `NotificationRetryTest#aMessageThatNeverLeftIsSentByTheJob`, `#anOrphanedClaimIsTakenOverOnceItsLeaseIsOver`.
  - Temporary failures retried, final ones not: `NotificationRetryTest#aTransientFailureIsRetriedAfterTheBackoff`, `#aPermanentFailureIsNotRetried`, `DeliveryClassificationTest`, `RetryBackoffTest`.
  - Never sent twice: `NotificationRetryTest#onlyOneOfManyConcurrentDispatchesSends`, `#anSmsWithoutAnAnswerIsNotSentAgain`, `#anAmbiguousAnswerIsOnlyRetriedByEmail`, `#theAttemptsOfAnEmailHaveTheSameIdempotencyKey`, `WebhookRetryTest`, `NotificationDispatchTest#aStaleWorkerChangesNothingOnceItsLeaseWasTakenOver`. A message that may have left is only sent again if its provider deduplicates it (Resend): otherwise it is a failure, with an alert.
  - An offer that expires before its message leaves is a failure too: `NotificationDispatchTest#anOfferThatExpiresBeforeAnyMessageLeavesIsAFailure`.
  - Failures logged as `NOTIFICATION_DELIVERY_FAILED`, then grouped in an email to the administrators: `NotificationRetryTest#givesUpLoudlyAfterTheLastAttempt`, `OpsAlertServiceTest`. That email is **off by default** (`OPS_ALERT_EMAIL_ENABLED`).
- **Delivery status (Loop 3)**: the clinic sees the delivery status of each message of a slot (`GET /api/slots/{slotId}/deliveries`), Twilio delivery failures raise the grouped `NOTIFICATION_DELIVERY_FAILED` alert, and the SMS latency is measured in `GET /api/admin/stats` (`smsLatency`).

## Ways of working

- **Simple for a busy clinic**: fewer steps rather than more options.
- **Small and reversible**: 1 task = 1 branch = 1 PR, completable in less than a day.
- **No proof, no merge**: never disable a test and never weaken a protection. Enforced for disabled, skipped and focused tests, and for builds that skip tests, by `scripts/check-no-disabled-tests.sh` / CI job `guards`. See `verify-creneaulibre` for the proof.

## Arpan's explicit green light is required for

- reading, modifying, or deleting production data, or running a migration on production;
- sending a message to a real person;
- touching pricing, Stripe, refunds, or trial duration;
- changing secrets, access, DNS, or Railway, Twilio, and Resend settings;
- modifying legal texts, consent wording, or SMS copy;
- adding a paid service or a vendor that receives patient data;
- disabling a test or weakening a protection.

## Autonomous bot scope

Bots autonomously handle code, tests, fixes, and PRs, using synthetic/dummy data.
