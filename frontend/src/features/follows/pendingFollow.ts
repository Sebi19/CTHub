const STORAGE_KEY = 'pending-follow';

export type PendingFollowKind = 'competition' | 'team' | 'profile';

export interface PendingFollow {
    kind: PendingFollowKind;
    /** Competition id, `{seasonId}/{fllId}` for a team, or the profile's `customUrl`. */
    key: string;
}

/** Remembers a follow click made while logged out, so it can be applied once signed in. */
export function setPendingFollow(pending: PendingFollow) {
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify(pending));
}

/** Reads and clears the pending follow, if any. */
export function takePendingFollow(): PendingFollow | null {
    const raw = sessionStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    sessionStorage.removeItem(STORAGE_KEY);
    try {
        return JSON.parse(raw) as PendingFollow;
    } catch {
        return null;
    }
}
