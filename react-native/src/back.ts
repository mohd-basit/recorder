/** A screen that handles Back itself first (the web preview walks its own history), set while it is open. */
export const backInterceptor: { current: null | (() => boolean) } = { current: null };
