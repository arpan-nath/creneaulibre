/** What the API answers when it has no free database connection. */
export const SERVICE_BUSY_BODY = {
  code: "SERVICE_BUSY",
  message: "Service momentanément occupé, réessayez dans quelques secondes.",
};

export const BUSY_TEXTS = {
  fr: "Service momentanément occupé, réessayez dans quelques secondes.",
  en: "The service is busy right now. Please try again in a few seconds.",
} as const;

/** After a dashboard action, which may have been processed. */
export const BUSY_ACTION_TEXTS = {
  fr: {
    form: "Service momentanément occupé, réessayez dans quelques secondes. Vérifiez la liste avant de réessayer, pour éviter un doublon.",
    slot: "Service momentanément occupé, réessayez dans quelques secondes. Vérifiez le statut du créneau avant de réessayer.",
    patient:
      "Service momentanément occupé, réessayez dans quelques secondes. Vérifiez le statut du patient avant de réessayer.",
    contact:
      "Service momentanément occupé, réessayez dans quelques secondes. Vérifiez les coordonnées enregistrées de la clinique avant de réessayer.",
  },
  en: {
    form: "The service is busy right now. Please try again in a few seconds. Check the list before trying again, to avoid a duplicate.",
    slot: "The service is busy right now. Please try again in a few seconds. Check the slot's status before trying again.",
    patient:
      "The service is busy right now. Please try again in a few seconds. Check the patient's status before trying again.",
    contact:
      "The service is busy right now. Please try again in a few seconds. Check the clinic's saved contact details before trying again.",
  },
} as const;
