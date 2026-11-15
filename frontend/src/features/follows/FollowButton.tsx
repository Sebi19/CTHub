import { useState, type MouseEvent } from 'react';
import { ActionIcon, Button, Tooltip } from '@mantine/core';
import { IconBell, IconBellRinging } from '@tabler/icons-react';
import { useTranslation } from 'react-i18next';
import { useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext.tsx';
import { type FollowTeamRef, useFollows } from './FollowsContext.tsx';
import { setPendingFollow } from './pendingFollow.ts';

export type FollowTarget =
    | { kind: 'competition'; id: number; name: string }
    | { kind: 'team'; team: FollowTeamRef }
    | { kind: 'profile'; profileUrl: string; name: string };

interface FollowButtonProps {
    target: FollowTarget;
    /** `button` shows a labelled follow/following button; `icon` is a compact bell for cards/tables. */
    variant?: 'button' | 'icon';
    size?: 'xs' | 'sm' | 'md';
}

const pendingKeyOf = (target: FollowTarget) => {
    switch (target.kind) {
        case 'competition': return { kind: 'competition' as const, key: String(target.id) };
        case 'profile': return { kind: 'profile' as const, key: target.profileUrl };
        case 'team': return { kind: 'team' as const, key: `${target.team.season.id}/${target.team.fllId}` };
    }
};

export function FollowButton({ target, variant = 'button', size = 'sm' }: FollowButtonProps) {
    const { t } = useTranslation();
    const { isAuthenticated } = useAuth();
    const navigate = useNavigate();
    const location = useLocation();
    const {
        enabled,
        isFollowingCompetition, isFollowingProfile, isFollowingTeam,
        toggleCompetition, toggleProfile, toggleTeam,
    } = useFollows();
    const [busy, setBusy] = useState(false);

    const following = target.kind === 'competition' ? isFollowingCompetition(target.id)
        : target.kind === 'profile' ? isFollowingProfile(target.profileUrl)
            : isFollowingTeam(target.team);

    const linkedProfile = target.kind === 'team' ? target.team.seasonTeamProfile?.profile : undefined;
    const tooltipLabel = linkedProfile ? t('app.follows.profile_tooltip', { name: linkedProfile.profileName }) : undefined;

    const onClick = async (event: MouseEvent) => {
        // Follow buttons sit on cards/rows/headers that navigate on click of their own.
        event.stopPropagation();
        event.preventDefault();

        if (!enabled) {
            setPendingFollow(pendingKeyOf(target));
            if (isAuthenticated) navigate('/complete-profile');
            else navigate('/login', { state: { from: location } });
            return;
        }

        setBusy(true);
        try {
            if (target.kind === 'competition') await toggleCompetition(target.id, target.name);
            else if (target.kind === 'profile') await toggleProfile(target.profileUrl, target.name);
            else await toggleTeam(target.team);
        } finally {
            setBusy(false);
        }
    };

    const label = t(following ? 'app.follows.following' : 'app.follows.follow');
    const Icon = following ? IconBellRinging : IconBell;

    const button = variant === 'icon' ? (
        <ActionIcon
            variant={following ? 'filled' : 'light'}
            color={following ? 'blue' : 'gray'}
            size={size === 'xs' ? 'md' : 'lg'}
            aria-label={label}
            loading={busy}
            onClick={(e) => void onClick(e)}
        >
            <Icon size={16} />
        </ActionIcon>
    ) : (
        <Button
            variant={following ? 'filled' : 'light'}
            color={following ? 'blue' : 'gray'}
            size={size}
            leftSection={<Icon size={16} />}
            loading={busy}
            onClick={(e) => void onClick(e)}
        >
            {label}
        </Button>
    );

    return tooltipLabel ? <Tooltip label={tooltipLabel}>{button}</Tooltip> : button;
}
