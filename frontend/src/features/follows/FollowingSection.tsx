import { Anchor, Button, Center, Group, Loader, Paper, Stack, Text, Title } from '@mantine/core';
import { IconTrash } from '@tabler/icons-react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router-dom';
import type { FollowDto } from '../../api/generated.ts';
import { FollowTargetTypeDto } from '../../api/generated.ts';
import { useFollows } from './FollowsContext.tsx';
import { getCompetitionPath } from '../../utils/routingUtils.ts';

const linkFor = (follow: FollowDto): string => {
    if (follow.competition) return getCompetitionPath(follow.competition.seasonId, follow.competition.urlPart, follow.competition.name);
    if (follow.teamProfile) return `/${follow.teamProfile.customUrl}`;
    if (follow.seasonTeam) return `/team/${follow.seasonTeam.seasonId}/${follow.seasonTeam.fllId}`;
    return '/';
};

const nameFor = (follow: FollowDto): string =>
    follow.competition?.name ?? follow.teamProfile?.displayName ?? follow.seasonTeam?.name ?? '';

export function FollowingSection() {
    const { t } = useTranslation();
    const { loading, follows, toggleCompetition, toggleProfile, toggleTeam } = useFollows();

    const unfollow = (follow: FollowDto) => {
        if (follow.competition) return toggleCompetition(follow.competition.id, follow.competition.name);
        if (follow.teamProfile) return toggleProfile(follow.teamProfile.customUrl, follow.teamProfile.displayName);
        if (follow.seasonTeam) {
            return toggleTeam({
                season: { id: follow.seasonTeam.seasonId },
                fllId: follow.seasonTeam.fllId,
                name: follow.seasonTeam.name,
            });
        }
        return Promise.resolve();
    };

    const competitions = follows.filter((f) => f.targetType === FollowTargetTypeDto.COMPETITION);
    const teams = follows.filter((f) => f.targetType !== FollowTargetTypeDto.COMPETITION);

    const renderRow = (follow: FollowDto) => (
        <Group key={follow.id} justify="space-between" wrap="nowrap">
            <Anchor component={Link} to={linkFor(follow)} size="sm" truncate="end">
                {nameFor(follow)}
            </Anchor>
            <Button
                variant="subtle"
                color="red"
                size="xs"
                leftSection={<IconTrash size={14} />}
                onClick={() => void unfollow(follow)}
            >
                {t('app.follows.settings.unfollow')}
            </Button>
        </Group>
    );

    return (
        <Paper withBorder radius="md" p="md">
            <Stack gap="md">
                <div>
                    <Title order={4}>{t('app.follows.settings.title')}</Title>
                    <Text size="sm" c="dimmed">{t('app.follows.settings.description')}</Text>
                </div>

                {loading ? (
                    <Center><Loader size="sm" /></Center>
                ) : follows.length === 0 ? (
                    <Text size="sm" c="dimmed">{t('app.follows.settings.empty')}</Text>
                ) : (
                    <>
                        <Stack gap="xs">
                            <Text fw={500} size="sm">{t('app.follows.settings.competitions_title')}</Text>
                            {competitions.length === 0 ? (
                                <Text size="sm" c="dimmed">{t('app.follows.settings.competitions_empty')}</Text>
                            ) : competitions.map(renderRow)}
                        </Stack>
                        <Stack gap="xs">
                            <Text fw={500} size="sm">{t('app.follows.settings.teams_title')}</Text>
                            {teams.length === 0 ? (
                                <Text size="sm" c="dimmed">{t('app.follows.settings.teams_empty')}</Text>
                            ) : teams.map(renderRow)}
                        </Stack>
                    </>
                )}
            </Stack>
        </Paper>
    );
}
