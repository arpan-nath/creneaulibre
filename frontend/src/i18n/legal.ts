import { CONTACT_EMAIL } from "@/lib/contact";
import type { Lang } from "./dictionaries";

/** A paragraph, or a bulleted list. */
type LegalBlock = string | readonly { term?: string; text: string }[];

export interface LegalContent {
  /** Text between a list item label and its description. */
  termSeparator?: string;
  title: string;
  updated: string;
  intro: string;
  sections: readonly { title: string; blocks: readonly LegalBlock[] }[];
}

// Kept out of the dictionaries: only the legal pages need to load these texts.

/** Hosting location and provider processing countries, approved by Arpan. */
export const PRIVACY_HOSTING_REGION: Record<Lang, string> = {
  fr: "Les données de CréneauLibre (application et base de données) sont hébergées par Railway à Amsterdam, aux Pays-Bas. Nos fournisseurs Twilio (SMS), Resend (courriels) et Stripe (paiements) peuvent traiter des renseignements aux États-Unis.",
  en: "CréneauLibre's data (application and database) is hosted by Railway in Amsterdam, the Netherlands. Our providers Twilio (text messages), Resend (email) and Stripe (payments) may process information in the United States.",
};

// PENDING ARPAN CONFIRMATION: keeping the most recent backup until a newer one replaces it.
export const PRIVACY_LATEST_BACKUP_RETENTION: Record<Lang, string> = {
  fr: "la plus récente est conservée jusqu'à ce qu'une nouvelle la remplace",
  en: "the most recent one is kept until a newer one replaces it",
};

export const privacy: Record<Lang, LegalContent> = {
  fr: {
    title: "Politique de confidentialité",
    updated: "Dernière mise à jour : 2 janvier 2027",
    intro: "Cette politique explique quels renseignements personnels CréneauLibre recueille, à quoi ils servent, qui les traite et comment exercer vos droits, conformément à la Loi 25 du Québec et à la Loi canadienne anti-pourriel (LCAP).",
    sections: [
      {
        title: "Responsable de la protection des renseignements personnels",
        blocks: [
          "CréneauLibre est exploité par Arpan Nath, qui agit aussi à titre de responsable de la protection des renseignements personnels au sens de la Loi 25.",
          [
            {
              term: "Nom",
              text: "Arpan Nath",
            },
            {
              term: "Courriel",
              text: CONTACT_EMAIL,
            },
            {
              term: "Lieu",
              text: "Québec, Canada",
            },
          ],
        ],
      },
      {
        title: "Renseignements recueillis",
        blocks: [
          "Nous recueillons les renseignements suivants :",
          [
            {
              term: "Clinique",
              text: "nom de la clinique, identifiant de sa page publique d'inscription, fuseau horaire, adresse courriel de contact (celle fournie lors de la création du compte), adresse et numéro de téléphone facultatifs, date de création, indication qu'il s'agit ou non d'une clinique de démonstration, et code secret de l'abonnement à son calendrier.",
            },
            {
              term: "Abonnement et facturation",
              text: "identifiants du client et de l'abonnement chez Stripe, forfait et état de l'abonnement, date de fin de l'essai gratuit, date de fin de la période en cours et date du dernier événement Stripe appliqué.",
            },
            {
              term: "Comptes d'utilisateur",
              text: "adresse courriel, mot de passe haché, clinique associée, rôle dans la clinique (propriétaire ou membre de l'équipe) et date de création du compte.",
            },
            {
              term: "Invitations à rejoindre une équipe",
              text: "adresse courriel de la personne invitée, rôle proposé, clinique, code secret de l'invitation, état de l'invitation, dates de création, d'acceptation et d'expiration.",
            },
            {
              term: "Services",
              text: "nom, durée, prix facultatif, clinique associée et date de création de chaque service.",
            },
            {
              term: "Créneaux publiés",
              text: "service, nom du praticien, date et heure de début et de fin, état du créneau, dates de création et de modification et, si une personne de la liste d'attente obtient le créneau, lien avec son inscription. Lorsqu'une clinique importe un calendrier sans indiquer de praticien, le titre de l'événement est enregistré comme nom du praticien ; ce titre peut contenir le nom ou le numéro de téléphone d'un patient.",
            },
            {
              term: "Patients et clients inscrits à une liste d'attente",
              text: "nom, adresse courriel ou numéro de téléphone (ou les deux), clinique, service choisi, canaux de notification choisis, état de l'inscription et date de l'inscription.",
            },
            {
              term: "Preuves de consentement",
              text: "date et heure du premier consentement et du consentement pour chaque canal (SMS et courriel), origine du consentement (formulaire public ou confirmation par la clinique), version du texte présenté et, lorsque la clinique a confirmé le consentement, identifiant du compte qui l'a confirmé.",
            },
            {
              term: "Désinscriptions et réactivation",
              text: "date et heure de la désinscription des SMS et de la désinscription des courriels de la clinique, information permettant de ne pas révéler une désinscription des SMS aux autres cliniques, et code secret du lien de désinscription des courriels. Lorsque nous recevons une réponse STOP ou START par SMS, un signalement de Twilio indiquant que le destinataire s'est désinscrit des SMS, ou une demande de désinscription des courriels, nous enregistrons temporairement le type de demande, le numéro de téléphone ou l'adresse courriel, la date de réception et, au besoin, la clinique ou l'inscription concernée. Nous ne conservons pas le texte des réponses SMS.",
            },
            {
              term: "Offres et suivi des messages",
              text: "lien entre chaque créneau offert et l'inscription à laquelle il est offert, code secret du lien permettant d'obtenir le créneau, état de l'offre, dates d'envoi, d'expiration et d'obtention du créneau ; pour chaque message, le canal, l'état de l'envoi, le nombre de tentatives, les dates des tentatives et de la livraison, l'identifiant du message chez le fournisseur et les codes d'erreur éventuels ; historique des SMS remis au fournisseur, lié à l'inscription, avec la date et l'heure.",
            },
            {
              term: "Journal d'audit",
              text: "adresse courriel, identifiant et rôle de la personne qui effectue une action dans la clinique, type d'action, élément concerné, date et détails de l'action, notamment l'adresse courriel des membres de l'équipe invités ou retirés. Ces renseignements y sont conservés à des fins de traçabilité, même après la suppression du compte d'un membre de l'équipe.",
            },
            {
              term: "Données techniques",
              text: "identifiants internes reliant ces renseignements entre eux et dates techniques nécessaires au traitement. Nous utilisons aussi l'adresse IP des requêtes, en mémoire, pour limiter le nombre de requêtes ; elle n'est pas enregistrée dans notre base de données.",
            },
            {
              term: "Cookie et stockage dans votre navigateur",
              text: "un cookie de session contient les identifiants du compte et de la clinique, le rôle et des dates de validité, pour maintenir la connexion au tableau de bord (24 heures au maximum). Le navigateur peut aussi conserver le choix de la langue et du thème d'affichage.",
            },
            {
              term: "Démonstration",
              text: "données fictives créées pour la clinique de démonstration, ainsi que les renseignements que le visiteur y ajoute ou y modifie, qui peuvent appartenir aux mêmes catégories que celles décrites ci-dessus. La démonstration n'envoie aucun SMS ni aucun courriel. Nous comptons aussi le nombre de démonstrations ouvertes chaque jour, sans renseignement permettant d'identifier les visiteurs.",
            },
          ],
        ],
      },
      {
        title: "Utilisation des renseignements",
        blocks: [
          "Les renseignements des personnes inscrites à une liste d'attente servent strictement à :",
          [
            {
              text: "leur envoyer des alertes lorsqu'un créneau annulé se libère ;",
            },
            {
              text: "gérer la liste d'attente de la clinique ;",
            },
            {
              text: "conserver la preuve de leur consentement et respecter leurs désinscriptions ;",
            },
            {
              text: "suivre l'envoi et la livraison des messages ;",
            },
            {
              text: "calculer des statistiques sur l'utilisation du service.",
            },
          ],
          "Les renseignements des comptes permettent aux cliniques et à leur équipe d'utiliser ces fonctions.",
          "Nous ne vendons aucun renseignement personnel et nous n'en transmettons aucun à des tiers à des fins de prospection ou de marketing.",
          "Certains de ces renseignements sont transmis aux fournisseurs de services énumérés ci-dessous afin de faire fonctionner le service.",
        ],
      },
      {
        title: "Fournisseurs de services",
        blocks: [
          "Pour faire fonctionner le service, nous faisons appel aux fournisseurs suivants, chacun pour un rôle précis :",
          [
            {
              term: "Railway",
              text: "hébergement de l'application et de la base de données MySQL.",
            },
            {
              term: "Cloudflare",
              text: "DNS et acheminement des courriels.",
            },
            {
              term: "Twilio",
              text: "envoi des SMS, suivi de leur livraison et réception des réponses de désinscription et de réactivation.",
            },
            {
              term: "Resend",
              text: "envoi des courriels transactionnels.",
            },
            {
              term: "Stripe",
              text: "facturation des cliniques. Notre base de données conserve les identifiants du client et de l'abonnement chez Stripe, et non les numéros de carte de crédit.",
            },
          ],
          (PRIVACY_HOSTING_REGION.fr + " Cloudflare peut traiter ou conserver des renseignements dans différents pays, selon ses propres pratiques."),
          "Une clinique peut s'abonner à son calendrier CréneauLibre depuis une application de calendrier, au moyen d'une adresse secrète. Toute personne ou application qui possède cette adresse peut consulter le nom de la clinique, son fuseau horaire et, pour chaque créneau réservé, offert ou obtenu, le service, les heures de début et de fin, le statut et le nom du praticien. Ce calendrier ne reprend pas les coordonnées enregistrées dans la liste d'attente. Toutefois, si la clinique a importé un calendrier et que le titre d'un événement contenait le nom ou le numéro de téléphone d'un patient, ce titre peut apparaître comme nom du praticien.",
        ],
      },
      {
        title: "Conservation des renseignements",
        blocks: [
          "La durée de conservation dépend du type de clinique :",
          [
            {
              term: "Cliniques",
              text: "les renseignements personnels sont conservés tant que le compte de la clinique est actif ou jusqu'à ce qu'une demande de suppression soit présentée.",
            },
            {
              term: "Cliniques de démonstration",
              text: "une tâche automatique supprime de la base de données les cliniques de démonstration créées depuis plus de 24 heures, ainsi que les renseignements qui leur sont liés (comptes, listes d'attente, créneaux, offres, messages et journal d'audit). La suppression n'a pas lieu exactement après 24 heures : elle se fait lors du passage de cette tâche et, si elle échoue, elle est reprise plus tard. Les demandes de désinscription ou de réactivation encore en attente restent enregistrées jusqu'à leur traitement. Le nombre quotidien de démonstrations ouvertes, qui ne contient aucun renseignement personnel, est conservé. Des copies antérieures peuvent subsister dans les sauvegardes et chez les fournisseurs.",
            },
            {
              term: "Journaux techniques",
              text: "les journaux techniques de l'application hébergés par Railway sont conservés par Railway pendant une durée qui dépend du forfait utilisé, actuellement 7 jours.",
            },
            {
              term: "Sauvegardes",
              text: ("Nos sauvegardes chiffrées de la base de données sont conservées 30 jours, puis supprimées automatiquement ; " + PRIVACY_LATEST_BACKUP_RETENTION.fr + "."),
            },
            {
              term: "Fournisseurs",
              text: "Twilio conserve par défaut les SMS et leurs enregistrements jusqu'à ce que leur suppression soit demandée ; ils sont accessibles dans ses journaux de messages pendant 13 mois par défaut, puis dans ses archives. Resend conserve, sur ses forfaits Free, Pro et Scale, les courriels et les journaux d'envoi pendant 30 jours. Cloudflare et nos autres fournisseurs conservent certaines données techniques, qui peuvent comprendre des adresses IP, selon leurs propres politiques de conservation.",
            },
          ],
          "Lorsqu'une clinique retire une personne de sa liste d'attente, l'inscription est marquée comme annulée, mais ses renseignements restent enregistrés. Les désinscriptions sont enregistrées avec les inscriptions à une liste d'attente : la suppression complète de toutes les inscriptions d'une personne, par exemple avec la suppression d'une clinique, peut aussi supprimer l'enregistrement de sa désinscription. Twilio conserve sa propre liste pour les SMS.",
          "Les demandes de désinscription et de réactivation en attente de traitement sont supprimées de la file d'attente après leur traitement. Une demande que le service ne reconnaît pas y reste jusqu'à son examen par un administrateur.",
        ],
      },
      {
        title: "Consentement et désinscription",
        blocks: [
          "Le consentement est demandé séparément pour chaque canal, SMS et courriel. Lorsqu'une personne s'inscrit elle-même en ligne, elle coche une case pour chaque canal choisi ; aucune case n'est cochée d'avance.",
          "Lorsqu'une clinique ajoute elle-même un patient à sa liste d'attente, elle doit attester, pour chaque moyen de contact saisi, que ce patient a accepté de recevoir des messages de la clinique par ce canal au sujet des places libérées. La clinique est responsable d'obtenir ce consentement avant l'ajout.",
          "Vous pouvez retirer votre consentement à tout moment : répondez STOP à un SMS pour ne plus recevoir de SMS de CréneauLibre, pour toutes les cliniques qui utilisent ce service, ou utilisez le lien de désinscription présent dans chaque courriel pour ne plus recevoir les courriels de cette clinique. La désinscription d'un canal ne s'applique pas à l'autre. La clinique ne peut pas annuler votre désinscription ni réactiver un canal dont vous vous êtes désinscrit.",
          "Une clinique peut voir le statut « SMS indisponible » pour une inscription à sa liste d'attente, sans en connaître la raison. Aucun SMS n'est envoyé pour cette inscription tant que ce statut s'applique. Les courriels restent possibles si la personne y a consenti et ne s'en est pas désinscrite.",
          "Si vous changez d'avis, envoyez START depuis le même numéro de téléphone au numéro de CréneauLibre (+1 438 839-7626). Cette demande lève la désinscription des SMS pour toutes les cliniques, à condition d'être reçue après votre dernière désinscription. Vous recevez de nouveau des SMS seulement pour les inscriptions où le SMS est un canal choisi et où un consentement aux SMS a déjà été enregistré. START ne crée pas de consentement pour une inscription qui n'en avait pas.",
          "START ne réactive pas les courriels. Si vous vous êtes désinscrit des courriels d'une clinique, le service ne permet pas de les réactiver.",
        ],
      },
      {
        title: "Vos droits",
        blocks: [
          "Conformément à la Loi 25 et à la LCAP, vous disposez en tout temps des droits suivants :",
          [
            {
              term: "Accès",
              text: "demander quels renseignements nous détenons à votre sujet et en obtenir une copie.",
            },
            {
              term: "Rectification",
              text: "faire corriger un renseignement inexact ou incomplet.",
            },
            {
              term: "Suppression",
              text: "demander la suppression de vos renseignements.",
            },
            {
              term: "Retrait du consentement",
              text: "vous désinscrire d'un canal (STOP pour les SMS, dans toutes les cliniques utilisant ce service ; lien de désinscription pour les courriels de la clinique concernée) ou demander à la clinique de vous retirer de la liste d'attente.",
            },
          ],
          ("Pour exercer ces droits, adressez-vous à votre clinique ou écrivez à " + CONTACT_EMAIL + ". Pour ne plus recevoir de SMS, vous pouvez aussi répondre STOP à l'un de nos messages."),
          "Vous pouvez également porter plainte auprès de la Commission d'accès à l'information du Québec (CAI).",
        ],
      },
      {
        title: "Nous joindre",
        blocks: [
          ("Pour toute question sur cette politique ou sur vos renseignements personnels, écrivez à Arpan Nath à " + CONTACT_EMAIL + "."),
        ],
      },
    ],
    termSeparator: " : ",
  },
  en: {
    title: "Privacy Policy",
    updated: "Last updated: January 2, 2027",
    intro: "This policy explains what personal information CréneauLibre collects, what it is used for, who processes it and how to exercise your rights, in accordance with Quebec's Law 25 and Canada's Anti-Spam Legislation (CASL).",
    sections: [
      {
        title: "Privacy officer",
        blocks: [
          "CréneauLibre is operated by Arpan Nath, who also acts as the person in charge of the protection of personal information (privacy officer) under Law 25.",
          [
            {
              term: "Name",
              text: "Arpan Nath",
            },
            {
              term: "Email",
              text: CONTACT_EMAIL,
            },
            {
              term: "Location",
              text: "Québec, Canada",
            },
          ],
        ],
      },
      {
        title: "Information we collect",
        blocks: [
          "We collect the following information:",
          [
            {
              term: "Clinic",
              text: "clinic name, identifier of its public sign-up page, time zone, contact email address (the one provided when the account was created), optional address and phone number, creation date, whether it is a demo clinic, and the secret code for subscribing to its calendar.",
            },
            {
              term: "Subscription and billing",
              text: "Stripe customer and subscription identifiers, subscription plan and status, end date of the free trial, end date of the current period and date of the last applied Stripe event.",
            },
            {
              term: "User accounts",
              text: "email address, hashed password, associated clinic, role in the clinic (owner or staff) and account creation date.",
            },
            {
              term: "Invitations to join a team",
              text: "email address of the invited person, proposed role, clinic, secret invitation code, invitation status, and creation, acceptance and expiration dates.",
            },
            {
              term: "Services",
              text: "name, duration, optional price, associated clinic and creation date of each service.",
            },
            {
              term: "Published slots",
              text: "service, practitioner name, start and end date and time, slot status, creation and modification dates and, if someone on the waitlist gets the slot, a link to their registration. When a clinic imports a calendar without specifying a practitioner, the event title is stored as the practitioner name; this title may contain a patient's name or phone number.",
            },
            {
              term: "Patients and clients on a waitlist",
              text: "name, email address or phone number (or both), clinic, chosen service, chosen notification channels, registration status and registration date.",
            },
            {
              term: "Proof of consent",
              text: "date and time of the first consent and of the consent for each channel (text message and email), source of the consent (public form or confirmation by the clinic), version of the text shown and, when the clinic confirmed the consent, identifier of the account that confirmed it.",
            },
            {
              term: "Unsubscribing and reactivating",
              text: "date and time of unsubscribing from text messages and from the clinic's emails, information that prevents a text message opt-out from being revealed to other clinics, and the secret code of the email unsubscribe link. When we receive a STOP or START reply by text message, a report from Twilio indicating that the recipient has unsubscribed from text messages, or a request to unsubscribe from emails, we temporarily record the type of request, the phone number or email address, the date received and, where needed, the clinic or registration concerned. We do not store the text of text message replies.",
            },
            {
              term: "Offers and message tracking",
              text: "link between each offered slot and the registration it is offered to, secret code of the link used to get the slot, offer status, the dates the offer was sent, expires and was claimed; for each message, the channel, sending status, number of attempts, dates of attempts and delivery, the message identifier at the provider and any error codes; history of text messages handed to the provider, linked to the registration, with the date and time.",
            },
            {
              term: "Audit log",
              text: "email address, identifier and role of the person who performs an action in the clinic, type of action, item concerned, date and details of the action, including the email address of team members who were invited or removed. This information is kept there for traceability, even after a team member's account is removed.",
            },
            {
              term: "Technical data",
              text: "internal identifiers linking this information together and technical dates needed for processing. We also use the IP address of requests, in memory, to limit the number of requests; it is not stored in our database.",
            },
            {
              term: "Cookie and browser storage",
              text: "a session cookie contains the account and clinic identifiers, the role and validity dates, to keep you signed in to the dashboard (24 hours at most). The browser may also store your choice of language and display theme.",
            },
            {
              term: "Demo",
              text: "fictitious data created for the demo clinic, as well as information that the visitor adds or changes there, which may fall into the same categories as those described above. The demo does not send any text message or email. We also count the number of demos opened each day, without information identifying the visitors.",
            },
          ],
        ],
      },
      {
        title: "How we use it",
        blocks: [
          "Information about people on a waitlist is used strictly to:",
          [
            {
              text: "send them alerts when a cancelled slot opens up;",
            },
            {
              text: "manage the clinic's waitlist;",
            },
            {
              text: "keep proof of their consent and honor their opt-outs;",
            },
            {
              text: "track the sending and delivery of messages;",
            },
            {
              text: "calculate statistics on the use of the service.",
            },
          ],
          "Account information lets clinics and their teams use these features.",
          "We do not sell any personal information, and we do not share it with third parties for prospecting or marketing.",
          "Some of this information is transmitted to the service providers listed below in order to operate the service.",
        ],
      },
      {
        title: "Service providers",
        blocks: [
          "To run the service, we rely on the following providers, each for a specific role:",
          [
            {
              term: "Railway",
              text: "hosting of the application and the MySQL database.",
            },
            {
              term: "Cloudflare",
              text: "DNS and email routing.",
            },
            {
              term: "Twilio",
              text: "SMS delivery, delivery tracking and receipt of unsubscribe and reactivation replies.",
            },
            {
              term: "Resend",
              text: "transactional emails.",
            },
            {
              term: "Stripe",
              text: "clinic billing. Our database stores the Stripe customer and subscription identifiers, not credit card numbers.",
            },
          ],
          (PRIVACY_HOSTING_REGION.en + " Cloudflare may process or store information in different countries, in accordance with its own practices."),
          "A clinic can subscribe to its CréneauLibre calendar from a calendar application, using a secret address. Anyone or any application with this address can view the clinic name, its time zone and, for each booked, open or claimed slot, the service, start and end times, status and practitioner name. This calendar does not include the contact details stored in the waitlist. However, if the clinic imported a calendar and an event title contained a patient's name or phone number, that title may appear as the practitioner name.",
        ],
      },
      {
        title: "Data retention",
        blocks: [
          "How long we keep information depends on the type of clinic:",
          [
            {
              term: "Clinics",
              text: "personal information is kept for as long as the clinic's account is active or until a deletion request is submitted.",
            },
            {
              term: "Demo clinics",
              text: "an automatic task deletes from the database demo clinics created more than 24 hours ago, along with the information linked to them (accounts, waitlists, slots, offers, messages and audit log). Deletion does not happen exactly after 24 hours: it takes place when this task runs and, if it fails, it is tried again later. Unsubscribe or reactivation requests that are still pending remain stored until they are processed. The daily count of demos opened, which contains no personal information, is kept. Earlier copies may remain in backups and with service providers.",
            },
            {
              term: "Technical logs",
              text: "Railway keeps the application's technical logs for a period that depends on the plan used, currently 7 days.",
            },
            {
              term: "Backups",
              text: ("Our encrypted database backups are kept for 30 days and then deleted automatically; " + PRIVACY_LATEST_BACKUP_RETENTION.en + "."),
            },
            {
              term: "Service providers",
              text: "by default, Twilio keeps text messages and their records until deletion is requested; they are available in its message logs for 13 months by default, and then in its archives. On its Free, Pro and Scale plans, Resend keeps emails and sending logs for 30 days. Cloudflare and our other providers keep certain technical data, which may include IP addresses, in accordance with their own retention policies.",
            },
          ],
          "When a clinic removes someone from its waitlist, the registration is marked as cancelled, but the person's information remains stored. Opt-outs are recorded with waitlist registrations: completely deleting all of a person's registrations, for example when a clinic is deleted, may also delete the record of their opt-out. Twilio keeps its own list for text messages.",
          "Unsubscribe and reactivation requests waiting to be processed are deleted from the queue after they are processed. A request that the service does not recognize remains there until an administrator reviews it.",
        ],
      },
      {
        title: "Consent and unsubscribing",
        blocks: [
          "Consent is requested separately for each channel, text message (SMS) and email. When people sign up online themselves, they check one box for each channel they choose; no box is checked in advance.",
          "When a clinic adds a patient to its waitlist itself, it must attest, for each contact method entered, that the patient agreed to receive messages from the clinic through that channel about freed-up slots. The clinic is responsible for obtaining this consent before adding the patient.",
          "You can withdraw your consent at any time: reply STOP to a text message to stop receiving text messages from CréneauLibre, for every clinic that uses this service, or use the unsubscribe link in every email to stop receiving emails from that clinic. Unsubscribing from one channel does not apply to the other. The clinic cannot reverse your opt-out or reactivate a channel you unsubscribed from.",
          "A clinic may see the status “SMS unavailable” for a registration on its waitlist, without knowing the reason. No text message is sent for this registration for as long as this status applies. Emails remain possible if the person consented to them and has not unsubscribed from them.",
          "If you change your mind, send START from the same phone number to the CréneauLibre number (+1 438 839-7626). This request lifts the text message opt-out for every clinic, provided it is received after your last opt-out. You will receive text messages again only for registrations where text message is a chosen channel and consent to text messages was already recorded. START does not create consent for a registration that had none.",
          "START does not reactivate emails. If you unsubscribed from a clinic's emails, the service does not allow you to reactivate them.",
        ],
      },
      {
        title: "Your rights",
        blocks: [
          "In accordance with Law 25 and CASL, you have the following rights at any time:",
          [
            {
              term: "Access",
              text: "find out what information we hold about you and get a copy of it.",
            },
            {
              term: "Rectification",
              text: "have inaccurate or incomplete information corrected.",
            },
            {
              term: "Deletion",
              text: "have your information deleted.",
            },
            {
              term: "Withdrawal of consent",
              text: "unsubscribe from a channel (STOP for text messages, for every clinic using this service; unsubscribe link for that clinic's emails) or ask the clinic to remove you from the waitlist.",
            },
          ],
          ("To exercise these rights, contact your clinic or write to " + CONTACT_EMAIL + ". To stop receiving text messages, you can also reply STOP to any of them."),
          "You also have the right to file a complaint with Quebec's Commission d'accès à l'information (CAI).",
        ],
      },
      {
        title: "Contact us",
        blocks: [
          ("For any question about this policy or your personal information, write to Arpan Nath at " + CONTACT_EMAIL + "."),
        ],
      },
    ],
    termSeparator: ": ",
  },
};

export const terms: Record<Lang, LegalContent> = {
  fr: {
    title: "Conditions d'utilisation",
    updated: "Dernière mise à jour : décembre 2026",
    intro:
      "Ces conditions encadrent l'utilisation de CréneauLibre par les cliniques, les salons et leur équipe. En utilisant le service, vous les acceptez.",
    sections: [
      {
        title: "Le service",
        blocks: [
          "CréneauLibre est une plateforme en ligne de gestion de liste d'attente et d'alertes de créneaux annulés, destinée aux cliniques et aux salons. Lorsqu'un rendez-vous est annulé, le créneau est offert par SMS ou courriel aux personnes inscrites à la liste d'attente.",
        ],
      },
      {
        title: "Essai gratuit et forfaits",
        blocks: [
          "Chaque nouvelle clinique profite d'un essai gratuit de 14 jours. Les forfaits offerts ensuite sont :",
          [
            { term: "Forfait Solo", text: "29\u00a0$ CA / mois" },
            { term: "Forfait Clinique", text: "49\u00a0$ CA / mois" },
          ],
          "Vous pouvez annuler votre abonnement en tout temps dans le portail de facturation Stripe.",
        ],
      },
      {
        title: "Responsabilités de la clinique",
        blocks: [
          "La clinique ou le salon qui utilise CréneauLibre s'engage à :",
          [
            {
              text: "respecter la Loi 25 du Québec et la Loi canadienne anti-pourriel (LCAP) à l'égard de ses patients et clients ;",
            },
            {
              text: "obtenir un consentement valide avant d'inscrire une personne à la liste d'attente ;",
            },
            {
              text: "donner suite sans délai aux demandes de désinscription et de retrait du consentement ;",
            },
            {
              text: "publier des créneaux exacts et à jour.",
            },
          ],
        ],
      },
      {
        title: "Utilisation acceptable",
        blocks: [
          "Il est interdit d'utiliser CréneauLibre pour :",
          [
            { text: "envoyer des pourriels ou des messages non sollicités ;" },
            { text: "transmettre des messages illégaux ;" },
            {
              text: "abuser de la plateforme ou en perturber le fonctionnement.",
            },
          ],
        ],
      },
      {
        title: "Disponibilité et limitation de responsabilité",
        blocks: [
          "Nous déployons des efforts raisonnables pour assurer le bon fonctionnement du service, qui est toutefois fourni « tel quel », sans garantie de disponibilité ininterrompue.",
          "Dans la mesure permise par la loi, CréneauLibre n'est pas responsable :",
          [
            { text: "des rendez-vous manqués ou des créneaux non comblés ;" },
            {
              text: "des retards de livraison des SMS attribuables aux fournisseurs de télécommunications ;",
            },
            { text: "des dommages indirects." },
          ],
        ],
      },
      {
        title: "Droit applicable",
        blocks: [
          "Ces conditions sont régies par les lois en vigueur dans la province de Québec, au Canada.",
        ],
      },
      {
        title: "Nous joindre",
        blocks: [
          `Pour toute question sur ces conditions, écrivez à ${CONTACT_EMAIL}.`,
        ],
      },
    ],
  },
  en: {
    title: "Terms of Service",
    updated: "Last updated: December 2026",
    intro:
      "These terms govern the use of CréneauLibre by clinics, salons and their teams. By using the service, you agree to them.",
    sections: [
      {
        title: "The service",
        blocks: [
          "CréneauLibre is an online waitlist and cancelled appointment slot alert platform for clinics and salons. When an appointment is cancelled, the slot is offered by text message or email to the people on the waitlist.",
        ],
      },
      {
        title: "Free trial and plans",
        blocks: [
          "Every new clinic gets a 14-day free trial. The plans available afterwards are:",
          [
            { term: "Solo plan", text: "$29 CAD / month" },
            { term: "Clinic plan (Clinique)", text: "$49 CAD / month" },
          ],
          "You can cancel your subscription at any time in the Stripe billing portal.",
        ],
      },
      {
        title: "Clinic responsibilities",
        blocks: [
          "Clinics and salons that use CréneauLibre agree to:",
          [
            {
              text: "comply with Quebec's Law 25 and Canada's Anti-Spam Legislation (CASL) in their dealings with patients and clients;",
            },
            {
              text: "obtain valid consent before adding anyone to the waitlist;",
            },
            {
              text: "promptly honour opt-outs and withdrawals of consent;",
            },
            { text: "publish accurate, up-to-date appointment slots." },
          ],
        ],
      },
      {
        title: "Acceptable use",
        blocks: [
          "You may not use CréneauLibre to:",
          [
            { text: "send spam or unsolicited messages;" },
            { text: "send unlawful messages;" },
            { text: "abuse the platform or disrupt its operation." },
          ],
        ],
      },
      {
        title: "Availability and limitation of liability",
        blocks: [
          "We make reasonable efforts to keep the service running properly, but it is provided “as is”, with no guarantee of uninterrupted availability.",
          "To the extent permitted by law, CréneauLibre is not liable for:",
          [
            { text: "missed bookings or unfilled slots;" },
            { text: "SMS delays caused by telecommunications carriers;" },
            { text: "indirect damages." },
          ],
        ],
      },
      {
        title: "Governing law",
        blocks: [
          "These terms are governed by the laws in force in the Province of Québec, Canada.",
        ],
      },
      {
        title: "Contact us",
        blocks: [
          `For any question about these terms, write to ${CONTACT_EMAIL}.`,
        ],
      },
    ],
  },
};
