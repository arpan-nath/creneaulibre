---
name: design-principles
description: CréneauLibre decision principles, untouchable rules and the actions that need Arpan's green light. Read before any product or technical choice, and when a lead agent splits the work.
---

# Design principles

Priorities, in order: **reliability > 2-minute clinic onboarding > sales**.

"Enforced by" names the test that fails if the rule is broken. Unless stated otherwise, backend tests run in both CI jobs `backend` (H2) and `backend-mysql` (MySQL 8).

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
  - `#anOptOutAppliesToTheMessagesAlreadyQueued`, `#aStopBlocksTheSmsOfAllTheClinics`, `#unsubscribingFromOneClinicDoesNotStopTheEmailsOfAnother`.
- **STOP by SMS**, for all the clinics: `TwilioWebhookApiTest#anOptOutKeywordAppliesToTheNumberInAllTheClinics`, `#theOptOutTypeStopOptsOutWhateverTheText`, `#refusesAnUnsignedOrTamperedRequest`.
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
  - Outside that path, the audit log: `AuditLogApiTest#neverShowsTheLogsOfAnotherClinic`.
- **Technical logs**, enforced by `NoPatientPiiInLogsGuardTest#theLifeOfAnOfferLogsNoPatientData` and `#aDemoLogsNoPatientData` (names, phones, emails, offer tokens). Providers and their failures: `NativeProvidersTest`, `NotificationSenderTest#theLogSenderLogsTheChannelWithoutAnyPatientData`.
- **Demo**: every demo is a separate clinic with fictitious patients, and sends nothing. Enforced by `DemoApiTest#eachCallCreatesAnIsolatedClinic`, `#seedsFiveWaitingPatientsWhoConsented`, `DemoClinicSeederTest#anIdAlreadyTakenLeavesNothingBehind`, `DemoClinicCleanupServiceTest#keepsEveryOtherClinicUntouched`, `CancelNotificationTest#aDemoClinicCreatesOffersWithoutSendingAnything`.

### 4. No offer once the slot is claimed, late patients are clearly informed, all eligible patients are notified at the same time

- **No offer after the claim**, enforced by `Rule4OfferFairnessGuardTest#nothingIsOfferedOnceTheSlotIsClaimed`, `OfferWaveTest#aConcurrentClaimPreventsAnyWave`, `OfferWaveTest#noWaveUnlessTheSlotIsOpen`.
- **Late patients**: `409 SLOT_ALREADY_CLAIMED` with a clear message, and the offer shown as `SUPERSEDED`. Enforced by `PublicOfferApiTest#theFirstClaimWinsAndTheOthersAreTold`, `#claimRefusalsFollowTheContractPriority`, `SlotClaimServiceTest#anExpiredOfferOnAClaimedSlotIsAlreadyClaimed`; screen in `ClaimOffer.test.tsx` (CI job `frontend`).
- **Everyone at once**: a cancellation notifies all the eligible patients, with the same deadline and no size limit. Enforced by `Rule4OfferFairnessGuardTest#aCancellationNotifiesAllTheEligiblePatientsTogether`, `ClinicApiTest#cancelOffersTheSlotToWaitingPatientsOfTheSameClinicAndService`.

How it works today, not to be overstated:

- Follow-up waves are limited. Once every offer of an open slot has expired, patients who were never offered it (they joined or became available since) are notified `OFFER_WAVE_SIZE` at a time (3 by default), first come first served: `OfferWaveTest#wavesFollowEachOtherUntilNobodyIsLeft`.
- Messages leave from a queue after the commit, and the slot is not checked again just before sending. A message created before the claim can therefore still leave shortly after it. No test covers this.

## No silent failures

Every delivery has a status visible to the clinic, with a retry and then an alert on failure.

**KNOWN GAP: not yet enforced — to be fixed by Loops 2 and 3.** Today there is a single attempt, and failures only appear in logs.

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
