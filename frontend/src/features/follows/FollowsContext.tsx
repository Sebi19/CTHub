import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { notifications as toasts } from '@mantine/notifications';
import { client } from '../../api.ts';
import { type FollowDto, FollowTargetTypeDto } from '../../api/generated.ts';
import { useAuth } from '../auth/AuthContext.tsx';
import { getCurrentSubscription, isPushSupported, resetPushPrompt } from '../notifications/push/pushSupport.ts';
import { takePendingFollow, type PendingFollow } from './pendingFollow.ts';

/** Enough of a season team to resolve its effective follow target (itself, or its linked profile). */
export interface FollowTeamRef {
    season: { id: string };
    fllId: string;
    name: string;
    seasonTeamProfile?: { profile: { profileUrl: string; profileName: string } };
}

interface FollowsContextType {
    /** `false` for anonymous users and accounts that still have to complete their profile. */
    enabled: boolean;
    loading: boolean;
    follows: FollowDto[];
    isFollowingCompetition: (competitionId: number) => boolean;
    isFollowingProfile: (profileUrl: string) => boolean;
    isFollowingTeam: (team: FollowTeamRef) => boolean;
    toggleCompetition: (competitionId: number, name: string) => Promise<void>;
    toggleProfile: (profileUrl: string, name: string) => Promise<void>;
    toggleTeam: (team: FollowTeamRef) => Promise<void>;
}

const FollowsContext = createContext<FollowsContextType | null>(null);

const isCompetitionFollow = (f: FollowDto, competitionId: number) =>
    f.targetType === FollowTargetTypeDto.COMPETITION && f.competition?.id === competitionId;

const isProfileFollow = (f: FollowDto, profileUrl: string) =>
    f.targetType === FollowTargetTypeDto.TEAM_PROFILE && f.teamProfile?.customUrl === profileUrl;

const isSeasonTeamFollow = (f: FollowDto, seasonId: string, fllId: string) =>
    f.targetType === FollowTargetTypeDto.SEASON_TEAM && f.seasonTeam?.seasonId === seasonId && f.seasonTeam.fllId === fllId;

export function FollowsProvider({ children }: { children: ReactNode }) {
    const { t } = useTranslation();
    const { isAuthenticated, user } = useAuth();
    const enabled = isAuthenticated && !!user?.profileComplete;

    const [follows, setFollows] = useState<FollowDto[]>([]);
    const [loading, setLoading] = useState(false);
    const pendingApplied = useRef(false);

    const load = useCallback(async () => {
        setLoading(true);
        try {
            const { data } = await client.api.listFollows();
            setFollows(data);
        } catch {
            // Buttons fall back to "not following"; the next mount tries again.
        } finally {
            setLoading(false);
        }
    }, []);

    useEffect(() => {
        if (enabled) {
            void load();
        } else {
            setFollows([]);
            pendingApplied.current = false;
        }
    }, [enabled, load]);

    /** Offers push again after a successful follow, same prompt as settings, just not snoozed. */
    const maybePromptPush = useCallback(async () => {
        try {
            if (!isPushSupported()) return;
            const subscription = await getCurrentSubscription();
            if (!subscription) resetPushPrompt();
        } catch {
            // Push is an extra; the follow itself already succeeded.
        }
    }, []);

    const applyPending = useCallback(async (pending: PendingFollow) => {
        try {
            let name: string | undefined;
            if (pending.kind === 'competition') {
                const { data } = await client.api.followCompetition(Number(pending.key));
                name = data.competition?.name;
            } else if (pending.kind === 'profile') {
                const { data } = await client.api.followProfile(pending.key);
                name = data.teamProfile?.displayName;
            } else {
                const [seasonId, fllId] = pending.key.split('/');
                const { data } = await client.api.followTeam(seasonId, fllId);
                name = data.seasonTeam?.name ?? data.teamProfile?.displayName;
            }
            await load();
            void maybePromptPush();
            toasts.show({ color: 'green', message: t('app.follows.pending_applied', { name: name ?? '' }) });
        } catch {
            toasts.show({ color: 'red', message: t('app.follows.follow_error') });
        }
    }, [load, maybePromptPush, t]);

    useEffect(() => {
        if (!enabled || pendingApplied.current) return;
        const pending = takePendingFollow();
        if (pending) {
            pendingApplied.current = true;
            void applyPending(pending);
        }
    }, [enabled, applyPending]);

    const isFollowingCompetition = useCallback(
        (competitionId: number) => follows.some((f) => isCompetitionFollow(f, competitionId)),
        [follows],
    );

    const isFollowingProfile = useCallback(
        (profileUrl: string) => follows.some((f) => isProfileFollow(f, profileUrl)),
        [follows],
    );

    const isFollowingSeasonTeam = useCallback(
        (seasonId: string, fllId: string) => follows.some((f) => isSeasonTeamFollow(f, seasonId, fllId)),
        [follows],
    );

    const isFollowingTeam = useCallback((team: FollowTeamRef) => {
        const linked = team.seasonTeamProfile?.profile;
        return linked ? isFollowingProfile(linked.profileUrl) : isFollowingSeasonTeam(team.season.id, team.fllId);
    }, [isFollowingProfile, isFollowingSeasonTeam]);

    /** Toggles a follow optimistically; restores the previous state and shows a red toast on failure. */
    const performToggle = useCallback(async (
        matches: (f: FollowDto) => boolean,
        follow: () => Promise<FollowDto>,
        unfollow: () => Promise<void>,
        displayName: string,
    ) => {
        const wasFollowing = follows.some(matches);
        const previous = follows;
        if (wasFollowing) {
            setFollows((current) => current.filter((f) => !matches(f)));
        }
        try {
            if (wasFollowing) {
                await unfollow();
            } else {
                const dto = await follow();
                setFollows((current) => [...current, dto]);
                void maybePromptPush();
            }
        } catch {
            setFollows(previous);
            toasts.show({
                color: 'red',
                message: t(wasFollowing ? 'app.follows.unfollow_error' : 'app.follows.follow_error', { name: displayName }),
            });
        }
    }, [follows, maybePromptPush, t]);

    const toggleCompetition = useCallback((competitionId: number, name: string) => performToggle(
        (f) => isCompetitionFollow(f, competitionId),
        async () => (await client.api.followCompetition(competitionId)).data,
        async () => { await client.api.unfollowCompetition(competitionId); },
        name,
    ), [performToggle]);

    const toggleProfile = useCallback((profileUrl: string, name: string) => performToggle(
        (f) => isProfileFollow(f, profileUrl),
        async () => (await client.api.followProfile(profileUrl)).data,
        async () => { await client.api.unfollowProfile(profileUrl); },
        name,
    ), [performToggle]);

    const toggleTeam = useCallback((team: FollowTeamRef): Promise<void> => {
        const linked = team.seasonTeamProfile?.profile;
        if (linked) return toggleProfile(linked.profileUrl, linked.profileName);
        return performToggle(
            (f) => isSeasonTeamFollow(f, team.season.id, team.fllId),
            async () => (await client.api.followTeam(team.season.id, team.fllId)).data,
            async () => { await client.api.unfollowTeam(team.season.id, team.fllId); },
            team.name,
        );
    }, [performToggle, toggleProfile]);

    const value = useMemo<FollowsContextType>(() => ({
        enabled, loading, follows,
        isFollowingCompetition, isFollowingProfile, isFollowingTeam,
        toggleCompetition, toggleProfile, toggleTeam,
    }), [enabled, loading, follows, isFollowingCompetition, isFollowingProfile, isFollowingTeam, toggleCompetition, toggleProfile, toggleTeam]);

    return <FollowsContext.Provider value={value}>{children}</FollowsContext.Provider>;
}

export const useFollows = () => {
    const context = useContext(FollowsContext);
    if (!context) throw new Error('useFollows must be used within a FollowsProvider');
    return context;
};
