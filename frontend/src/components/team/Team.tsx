"use client";

import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
  type FormEvent,
  type ReactNode,
} from "react";
import type { Dictionary } from "@/i18n/dictionaries";
import { useLanguage } from "@/i18n/LanguageProvider";
import {
  ApiError,
  createStaffInvitation,
  getStaff,
  isRateLimited,
  removeStaffMember,
  revokeStaffInvitation,
} from "@/lib/api";
import { formatDate, formatDateTime } from "@/lib/datetime";
import {
  expireSession,
  refreshSession,
  type AuthenticatedState,
} from "@/lib/session";
import { useNow } from "@/lib/subscription";
import { EMAIL_PATTERN, toHttpUrl } from "@/lib/validation";
import type {
  StaffInvitationDto,
  StaffMemberDto,
  StaffOverviewDto,
} from "@/types/api";
import { ClinicPage, useClinicData } from "../dashboard/ClinicPage";
import { ConfirmAction } from "../dashboard/ConfirmAction";
import { RoleBadge } from "../dashboard/DashboardNav";
import { ShareLink } from "../dashboard/ShareLink";
import {
  Badge,
  emptyList,
  fill,
  isAuthError,
  isForbidden,
  isUncertain,
  listItem,
  PanelLayout,
  useAction,
} from "../dashboard/shared";
import { FormAlert, FormStatus, TextField } from "../fields";
import { RequireSession } from "../RequireSession";
import { infoBox, primaryButton } from "../styles";

/** Keys rather than texts, so that messages follow a language change. */
type MessageKey = keyof Dictionary["team"];

export function Team() {
  const { t } = useLanguage();
  return (
    <RequireSession loadingLabel={t.team.loading}>
      {(auth) => (
        // Two accounts of one clinic do not see the same data: the key drops
        // the previous account's invitations when the account changes.
        <ClinicTeam
          key={`${auth.session.clinicId}-${auth.session.email}`}
          auth={auth}
        />
      )}
    </RequireSession>
  );
}

function ClinicTeam({
  auth: { session, epoch },
}: {
  auth: AuthenticatedState;
}) {
  const { clinicId } = session;
  const { t } = useLanguage();
  const m = t.team;
  const isOwner = session.role === "OWNER";
  const read = useCallback(
    (signal: AbortSignal) => getStaff(clinicId, signal),
    [clinicId],
  );
  const source = useClinicData<StaffOverviewDto>(read, epoch);

  /** Side effects and message shared by every failed write. */
  function toCommonError(error: unknown, uncertain: MessageKey): MessageKey {
    if (isAuthError(error)) expireSession(epoch);
    else if (isForbidden(error)) {
      // The displayed role may be out of date.
      void refreshSession();
      return "errorForbidden";
    } else if (isRateLimited(error)) return "errorRateLimited";
    else if (isUncertain(error)) {
      source.refresh();
      return uncertain;
    }
    return "errorGeneric";
  }

  async function invite(email: string): Promise<StaffInvitationDto> {
    const invitation = await createStaffInvitation(clinicId, email);
    source.update((data) => ({
      ...data,
      invitations: [
        ...data.invitations.filter(({ id }) => id !== invitation.id),
        invitation,
      ],
    }));
    return invitation;
  }

  function toInviteError(error: unknown): MessageKey {
    if (error instanceof ApiError) {
      if (error.code === "INVITATION_ALREADY_PENDING") {
        // It may have been created from another tab.
        source.refresh();
        return "errorPending";
      }
      if (error.code === "EMAIL_ALREADY_EXISTS") return "errorEmailTaken";
      if (error.status === 400) return "errorInvalid";
    }
    return toCommonError(error, "inviteUncertain");
  }

  async function revoke({ id }: StaffInvitationDto) {
    await revokeStaffInvitation(clinicId, id);
    source.update((data) => ({
      ...data,
      invitations: data.invitations.filter((item) => item.id !== id),
    }));
  }

  function toRevokeError(error: unknown): MessageKey {
    if (
      error instanceof ApiError &&
      (error.status === 404 || error.status === 409)
    ) {
      source.refresh();
      return "revokeNotFound";
    }
    return toCommonError(error, "revokeUncertain");
  }

  async function remove({ id }: StaffMemberDto) {
    await removeStaffMember(clinicId, id);
    source.update((data) => ({
      ...data,
      members: data.members.filter((item) => item.id !== id),
    }));
  }

  function toRemoveError(error: unknown): MessageKey {
    if (error instanceof ApiError) {
      if (error.status === 400) return "removeRefused";
      if (error.status === 404) {
        source.refresh();
        return "removeNotFound";
      }
    }
    return toCommonError(error, "removeUncertain");
  }

  return (
    <ClinicPage
      page="team"
      title={m.title}
      session={session}
      source={source}
      loadingLabel={m.loading}
      loadFailed={m.loadFailed}
    >
      {({ members, invitations }) => {
        const memberList = (
          <MemberList
            members={members}
            currentEmail={session.email}
            canRemove={isOwner}
            onRemove={remove}
            toError={toRemoveError}
          />
        );
        if (!isOwner) {
          return (
            <section aria-labelledby="team-members-title">
              <h2 id="team-members-title" className="mb-4 text-xl font-semibold tracking-tight">
                {m.membersTitle}
              </h2>
              <p className={`${infoBox} mb-4`}>
                {m.ownerOnly}
              </p>
              {memberList}
            </section>
          );
        }
        // Newest first, so that a new invitation shows up at the top.
        const pending = invitations
          .filter(({ status }) => status === "PENDING")
          .sort((a, b) => b.id - a.id);
        return (
          <PanelLayout
            title={m.membersTitle}
            formId="team-invite"
            formTitle={m.inviteTitle}
            form={
              <InviteForm
                invitations={pending}
                onInvite={invite}
                toError={toInviteError}
              />
            }
          >
            {memberList}
            <h3 className="mt-10 mb-4 text-lg font-semibold tracking-tight">
              {m.invitationsTitle}
            </h3>
            <InvitationList
              invitations={pending}
              onRevoke={revoke}
              toError={toRevokeError}
            />
          </PanelLayout>
        );
      }}
    </ClinicPage>
  );
}

function InviteForm({
  invitations,
  onInvite,
  toError,
}: {
  invitations: StaffInvitationDto[];
  onInvite: (email: string) => Promise<StaffInvitationDto>;
  toError: (error: unknown) => MessageKey;
}) {
  const { t } = useLanguage();
  const m = t.team;
  const [email, setEmail] = useState("");
  const [fieldError, setFieldError] = useState<MessageKey | null>(null);
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [created, setCreated] = useState<StaffInvitationDto | null>(null);
  const { pending, run } = useAction();
  // The confirmation no longer holds once the invitation is revoked.
  const confirmed =
    created !== null && invitations.some(({ id }) => id === created.id);

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    void run(async () => {
      setFormError(null);
      setCreated(null);
      const value = email.trim();
      const error = !value
        ? "required"
        : EMAIL_PATTERN.test(value)
          ? null
          : "emailInvalid";
      setFieldError(error);
      if (error) {
        form.querySelector<HTMLInputElement>('[name="email"]')?.focus();
        return;
      }
      try {
        setCreated(await onInvite(value));
        setEmail("");
      } catch (cause) {
        setFormError(toError(cause));
      }
    });
  }

  return (
    <form noValidate onSubmit={handleSubmit} className="space-y-5">
      <p className="text-sm text-stone-700">{m.inviteIntro}</p>
      <TextField
        id="team-invite-email"
        name="email"
        type="email"
        label={m.email}
        required
        readOnly={pending}
        maxLength={255}
        autoComplete="off"
        value={email}
        error={fieldError ? m[fieldError] : undefined}
        onChange={(value) => {
          setEmail(value);
          setFieldError(null);
        }}
      />
      <FormAlert message={formError && m[formError]} />
      <button
        type="submit"
        disabled={pending}
        className={`${primaryButton} w-full`}
      >
        {pending ? m.inviting : m.invite}
      </button>
      <FormStatus
        message={confirmed && fill(m.invited, { email: created.email })}
      />
    </form>
  );
}

/** Outcome of the last removal of an item; error is null on success. */
interface Outcome {
  /** Kept here because the item may leave the list. */
  email: string;
  error: MessageKey | null;
}

interface RemovableItem {
  id: number;
  email: string;
}

/**
 * Removes list items one by one, each with its own outcome. The focus goes to
 * the outcome, since the button that was used may be gone.
 */
function useRemovals<T extends RemovableItem>({
  prefix,
  items,
  onRemove,
  toError,
}: {
  /** Makes the ids of the outcome nodes unique in the page. */
  prefix: string;
  items: T[];
  onRemove: (item: T) => Promise<void>;
  toError: (error: unknown) => MessageKey;
}) {
  const [outcomes, setOutcomes] = useState<Record<number, Outcome>>({});
  const orphansRef = useRef<HTMLDivElement>(null);
  /** Item whose outcome was last given the focus. */
  const focusedIdRef = useRef<number | null>(null);
  const outcomeId = (id: number) => `${prefix}-outcome-${id}`;

  /** Outcomes whose item is no longer listed: every success ends up here. */
  const orphans = Object.entries(outcomes).filter(
    ([id]) => !items.some((item) => item.id === Number(id)),
  );

  // When the focused outcome leaves with its item, the focus follows it.
  useEffect(() => {
    const id = focusedIdRef.current;
    if (id === null || items.some((item) => item.id === id)) return;
    focusedIdRef.current = null;
    if (document.activeElement === document.body) orphansRef.current?.focus();
  }, [items]);

  // Next keeps the page mounted when leaving it: do not show old outcomes when
  // coming back.
  useLayoutEffect(() => () => setOutcomes({}), []);

  async function remove(item: T) {
    // Drops this item's last outcome, and the successes already announced.
    setOutcomes((current) =>
      Object.fromEntries(
        Object.entries(current).filter(
          ([id, { error }]) => error && Number(id) !== item.id,
        ),
      ),
    );
    let error: MessageKey | null = null;
    try {
      await onRemove(item);
    } catch (cause) {
      error = toError(cause);
    }
    setOutcomes((current) => ({
      ...current,
      [item.id]: { email: item.email, error },
    }));

    const node = document.getElementById(outcomeId(item.id));
    const active = document.activeElement;
    // The user has already moved on, for example to another item.
    if (
      active &&
      active !== document.body &&
      !node?.closest("li")?.contains(active)
    ) {
      return;
    }
    focusedIdRef.current = item.id;
    (node ?? orphansRef.current)?.focus();
  }

  return { outcomes, orphans, orphansRef, outcomeId, remove };
}

/** List whose items can be removed, with their outcomes. */
function RemovableList<T extends RemovableItem>({
  prefix,
  items,
  empty,
  success,
  onRemove,
  toError,
  children,
}: {
  prefix: string;
  items: T[];
  empty?: string;
  /** Confirmation text, with an {email} placeholder. */
  success: string;
  onRemove: (item: T) => Promise<void>;
  toError: (error: unknown) => MessageKey;
  children: (item: T, remove: () => Promise<void>) => ReactNode;
}) {
  const { t } = useLanguage();
  const m = t.team;
  const { outcomes, orphans, orphansRef, outcomeId, remove } = useRemovals({
    prefix,
    items,
    onRemove,
    toError,
  });

  return (
    <>
      <div
        ref={orphansRef}
        tabIndex={-1}
        className={`outline-none ${orphans.length > 0 ? "mb-4 space-y-3" : ""}`}
      >
        {orphans.map(([id, { email, error }]) =>
          error ? (
            <FormAlert
              key={id}
              message={
                <>
                  <strong className="break-all">{email}</strong> — {m[error]}
                </>
              }
            />
          ) : (
            <FormStatus key={id} message={fill(success, { email })} />
          ),
        )}
      </div>
      {items.length === 0 && empty && <p className={emptyList}>{empty}</p>}
      {items.length > 0 && (
        <ul className="space-y-3">
          {items.map((item) => {
            const error = outcomes[item.id]?.error;
            return (
              <li key={item.id} className={listItem}>
                {children(item, () => remove(item))}
                <div
                  id={outcomeId(item.id)}
                  tabIndex={-1}
                  className={`outline-none ${error ? "mt-3" : ""}`}
                >
                  <FormAlert message={error && m[error]} />
                </div>
              </li>
            );
          })}
        </ul>
      )}
    </>
  );
}

function MemberList({
  members,
  currentEmail,
  canRemove,
  onRemove,
  toError,
}: {
  members: StaffMemberDto[];
  currentEmail: string;
  canRemove: boolean;
  onRemove: (member: StaffMemberDto) => Promise<void>;
  toError: (error: unknown) => MessageKey;
}) {
  const { t, lang } = useLanguage();
  const m = t.team;

  return (
    <RemovableList
      prefix="team-member"
      items={members}
      success={m.removed}
      onRemove={onRemove}
      toError={toError}
    >
      {(member, remove) => {
        const isSelf =
          member.email.toLowerCase() === currentEmail.toLowerCase();
        return (
          <>
            <div className="flex items-start justify-between gap-3">
              <p className="min-w-0 font-semibold break-all">
                {member.email}
                {isSelf && (
                  <span className="font-normal text-stone-600"> ({m.you})</span>
                )}
              </p>
              <RoleBadge role={member.role} />
            </div>
            <p className="mt-1 text-sm text-stone-700">
              {fill(m.memberSince, { date: formatDate(member.createdAt, lang) })}
            </p>
            {canRemove && member.role === "STAFF" && !isSelf && (
              <ConfirmAction
                label={m.remove}
                target={member.email}
                question={fill(m.removeQuestion, { email: member.email })}
                confirmLabel={m.removeConfirm}
                pendingLabel={m.removing}
                onConfirm={remove}
              />
            )}
          </>
        );
      }}
    </RemovableList>
  );
}

/**
 * Absolute link to share. inviteUrl is normally absolute; if it is not, the
 * link is rebuilt from the token that ends it. null if there is no token.
 */
function resolveInviteUrl(
  inviteUrl: string | null | undefined,
  origin: string,
): string | null {
  const url = toHttpUrl(inviteUrl);
  if (url) return url;
  const token = /([\w-]+)\/?$/.exec(inviteUrl?.trim() ?? "")?.[1];
  return token ? `${origin}/invite/${encodeURIComponent(token)}` : null;
}

function InvitationList({
  invitations,
  onRevoke,
  toError,
}: {
  invitations: StaffInvitationDto[];
  onRevoke: (invitation: StaffInvitationDto) => Promise<void>;
  toError: (error: unknown) => MessageKey;
}) {
  const { t, lang } = useLanguage();
  const m = t.team;
  const now = useNow();

  return (
    <RemovableList
      prefix="team-invitation"
      items={invitations}
      empty={m.invitationsEmpty}
      success={m.revoked}
      onRemove={onRevoke}
      toError={toError}
    >
      {(invitation, revoke) => {
        const { email, expiresAt, inviteUrl } = invitation;
        // The API may still say PENDING for a while after the expiration.
        const expired = Date.parse(expiresAt) <= now;
        const path = resolveInviteUrl(inviteUrl, "");
        return (
          <>
            <div className="flex items-start justify-between gap-3">
              <p className="min-w-0 font-semibold break-all">{email}</p>
              <Badge
                tone={expired ? "muted" : "warning"}
                label={expired ? m.invitationExpired : m.invitationPending}
              />
            </div>
            <p className="mt-1 text-sm text-stone-700 tabular-nums">
              {fill(m.expiresAt, { date: formatDateTime(expiresAt, lang) })}
            </p>
            {!expired && path && (
              // Not opened from here: accepting it would replace the owner's
              // session in this browser.
              <ShareLink
                path={path}
                resolve={(origin) => resolveInviteUrl(inviteUrl, origin) ?? path}
                target={email}
                label={m.inviteLink}
                copyLabel={m.copyInvite}
                canOpen={false}
              />
            )}
            <ConfirmAction
              label={m.revoke}
              target={email}
              question={fill(m.revokeQuestion, { email })}
              confirmLabel={m.revokeConfirm}
              pendingLabel={m.revoking}
              onConfirm={revoke}
            />
          </>
        );
      }}
    </RemovableList>
  );
}
