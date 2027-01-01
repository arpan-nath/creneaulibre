/** What the API answers when it has no free database connection. */
export const SERVICE_BUSY_BODY = {
  code: "SERVICE_BUSY",
  message: "Service momentanément occupé, réessayez dans quelques secondes.",
};

export const BUSY_TEXTS = {
  fr: "Service momentanément occupé, réessayez dans quelques secondes.",
  en: "The service is busy right now. Please try again in a few seconds.",
} as const;
