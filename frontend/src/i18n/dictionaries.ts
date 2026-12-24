const fr = {
  header: {
    home: "CréneauLibre, accueil",
    login: "Espace clinique",
    language: "Langue",
  },
  home: {
    title: "Un rendez-vous annulé trouve preneur tout seul.",
    intro:
      "CréneauLibre propose automatiquement chaque annulation à votre liste d'attente, par SMS ou courriel. Le premier patient qui répond obtient la place.",
    cta: "Commencer avec ma clinique",
    howLink: "Voir comment ça marche",
    demoTitle: "Exemple d'une journée",
    demoBooked: "Réservé",
    demoCancelled: "Annulé",
    demoFilled: "Repris par la liste d'attente",
    demoServiceA: "Nettoyage dentaire",
    demoServiceB: "Examen annuel",
    demoServiceC: "Physiothérapie",
    clinicsTitle: "Pour les cliniques",
    clinicsText:
      "Plus besoin d'appeler les patients un par un. Vous annulez le rendez-vous, la liste d'attente est prévenue.",
    patientsTitle: "Pour les patients",
    patientsText:
      "Un clic depuis le SMS ou le courriel suffit, sans créer de compte. Premier arrivé, premier servi, et jamais de double réservation.",
    howTitle: "Comment ça marche",
    step1Title: "Un rendez-vous est annulé",
    step1Text: "La clinique libère le créneau dans CréneauLibre.",
    step2Title: "La liste d'attente est prévenue",
    step2Text:
      "Les patients qui attendent ce service reçoivent un lien personnel par SMS ou courriel.",
    step3Title: "Le premier qui clique l'obtient",
    step3Text:
      "Le créneau lui est attribué. Les autres voient aussitôt qu'il n'est plus libre.",
  },
  auth: {
    title: "Espace clinique",
    modes: "Connexion ou inscription",
    loginTab: "Connexion",
    registerTab: "Inscription",
    clinicName: "Nom de la clinique",
    email: "Courriel",
    password: "Mot de passe",
    passwordHint: "Au moins 8 caractères.",
    loginSubmit: "Se connecter",
    loginLoading: "Connexion en cours…",
    registerSubmit: "Créer le compte",
    registerLoading: "Création du compte…",
    required: "Ce champ est requis.",
    emailInvalid: "Entrez un courriel valide, par exemple nom@clinique.ca.",
    passwordShort: "Le mot de passe doit contenir au moins 8 caractères.",
    errorCredentials: "Courriel ou mot de passe incorrect.",
    errorEmailTaken:
      "Un compte existe déjà avec ce courriel. Connectez-vous plutôt.",
    errorInvalid:
      "Certaines informations ont été refusées. Vérifiez les champs et réessayez.",
    errorNetwork:
      "Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
    loginSuccess: "Vous êtes connecté",
    registerSuccess: "Votre compte est créé",
    successText: "Le tableau de bord de la clinique arrive bientôt.",
    signedInAs: "Compte :",
    backHome: "Retour à l'accueil",
  },
  claim: {
    loading: "Chargement de votre offre…",
    title: "Un créneau s'est libéré",
    intro: "Réclamez-le vite : la première personne qui répond l'obtient.",
    clinic: "Clinique",
    service: "Service",
    practitioner: "Praticien",
    date: "Date",
    time: "Heure",
    expires: "Offre valable jusqu'au",
    submit: "Réclamer ce créneau",
    submitting: "Réservation en cours…",
    confirmedTitle: "Votre rendez-vous est confirmé",
    confirmedText: "Le créneau est à vous. Notez bien la date et l'heure.",
    takenTitle: "Ce créneau est déjà pris",
    takenText:
      "Une autre personne a été plus rapide. Vous n'avez rien à faire.",
    alreadyClaimedText:
      "Ce créneau a déjà été réclamé avec ce lien. Si c'était vous, votre rendez-vous tient toujours.",
    expiredTitle: "Cette offre a expiré",
    expiredText: "Ce lien ne permet plus de réclamer le créneau.",
    notFoundTitle: "Offre introuvable",
    notFoundText:
      "Vérifiez que le lien du SMS ou du courriel est complet, puis ouvrez-le de nouveau.",
    errorTitle: "Une erreur est survenue",
    errorLoadText:
      "Impossible d'afficher votre offre. Vérifiez votre connexion et réessayez.",
    errorClaimText:
      "Nous n'avons pas pu confirmer la réservation. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
  },
};

export type Dictionary = typeof fr;

const en: Dictionary = {
  header: {
    home: "CréneauLibre, home",
    login: "Clinic sign-in",
    language: "Language",
  },
  home: {
    title: "Cancelled appointments that fill themselves.",
    intro:
      "CréneauLibre automatically offers every cancellation to your waitlist by text or email. The first patient to respond gets the spot.",
    cta: "Get started with my clinic",
    howLink: "See how it works",
    demoTitle: "Example of a day",
    demoBooked: "Booked",
    demoCancelled: "Cancelled",
    demoFilled: "Filled from the waitlist",
    demoServiceA: "Dental cleaning",
    demoServiceB: "Annual exam",
    demoServiceC: "Physiotherapy",
    clinicsTitle: "For clinics",
    clinicsText:
      "No more calling patients one by one. You cancel the appointment, and the waitlist is notified.",
    patientsTitle: "For patients",
    patientsText:
      "One click from the text or email is enough, with no account to create. First come, first served, and never a double booking.",
    howTitle: "How it works",
    step1Title: "An appointment is cancelled",
    step1Text: "The clinic releases the slot in CréneauLibre.",
    step2Title: "The waitlist is notified",
    step2Text:
      "Patients waiting for that service receive a personal link by text or email.",
    step3Title: "The first to click gets it",
    step3Text:
      "The slot is theirs. Everyone else sees right away that it is no longer available.",
  },
  auth: {
    title: "Clinic sign-in",
    modes: "Sign in or sign up",
    loginTab: "Sign in",
    registerTab: "Sign up",
    clinicName: "Clinic name",
    email: "Email",
    password: "Password",
    passwordHint: "At least 8 characters.",
    loginSubmit: "Sign in",
    loginLoading: "Signing in…",
    registerSubmit: "Create account",
    registerLoading: "Creating account…",
    required: "This field is required.",
    emailInvalid: "Enter a valid email, for example name@clinic.ca.",
    passwordShort: "The password must be at least 8 characters long.",
    errorCredentials: "Incorrect email or password.",
    errorEmailTaken:
      "An account already exists with this email. Sign in instead.",
    errorInvalid:
      "Some of the information was rejected. Check the fields and try again.",
    errorNetwork:
      "Could not reach the server. Check your connection and try again.",
    errorGeneric: "Something went wrong. Try again in a moment.",
    loginSuccess: "You are signed in",
    registerSuccess: "Your account has been created",
    successText: "The clinic dashboard is coming soon.",
    signedInAs: "Account:",
    backHome: "Back to home",
  },
  claim: {
    loading: "Loading your offer…",
    title: "A slot has opened up",
    intro: "Claim it soon: the first person to respond gets it.",
    clinic: "Clinic",
    service: "Service",
    practitioner: "Practitioner",
    date: "Date",
    time: "Time",
    expires: "Offer valid until",
    submit: "Claim this slot",
    submitting: "Booking…",
    confirmedTitle: "Your appointment is confirmed",
    confirmedText: "The slot is yours. Make a note of the date and time.",
    takenTitle: "This slot is already taken",
    takenText: "Someone else was faster. There is nothing you need to do.",
    alreadyClaimedText:
      "This slot was already claimed with this link. If that was you, your appointment still stands.",
    expiredTitle: "This offer has expired",
    expiredText: "This link can no longer be used to claim the slot.",
    notFoundTitle: "Offer not found",
    notFoundText:
      "Check that the link from the text or email is complete, then open it again.",
    errorTitle: "Something went wrong",
    errorLoadText:
      "We could not display your offer. Check your connection and try again.",
    errorClaimText:
      "We could not confirm the booking. Check your connection and try again.",
    retry: "Try again",
  },
};

export const dictionaries = { fr, en };

export type Lang = keyof typeof dictionaries;

export const LANGS: readonly Lang[] = ["fr", "en"];
export const DEFAULT_LANG: Lang = "fr";
