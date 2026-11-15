import {
    Container,
    Title,
    Text,
    Group,
    Stack,
    Paper,
    Center,
    Loader,
    ThemeIcon,
    Flex
} from '@mantine/core';
import {IconBuildingBank, IconCalendarStats, IconMapPin} from '@tabler/icons-react';
import {useLocation, useNavigate, useParams} from 'react-router-dom';
import {SeasonTeamDetails} from "../seasonTeam/SeasonTeamDetails.tsx";
import {useEffect, useMemo, useState} from "react";
import type {TeamProfileDetailsDto} from "../../api/generated.ts";
import {useDocumentTitle, useMediaQuery} from "@mantine/hooks";
import {client} from "../../api.ts";
import {useTranslation} from "react-i18next";
import dayjs from "dayjs";
import {getCompetitionsListLink, navigateBack} from "../../utils/routingUtils.ts";
import {ProfileAvatar} from "../common/team/avatar/ProfileAvatar.tsx";
import {type SwipeableTabItem, SwipeableTabs} from "../common/layout/SwipeableTabs.tsx";
import {NotFoundPage} from "../error/NotFoundPage.tsx";
import {ServerErrorPage} from "../error/ServerErrorPage.tsx";
import {NavigateBackButton} from "../common/navigation/NavigateBackButton.tsx";
import {useAppContext} from "../../hooks/AppContext.tsx";
import {FollowButton} from "../follows/FollowButton.tsx";

export const TeamProfileDetailPage = () => {
    const {t} = useTranslation();
    const navigate = useNavigate();
    const location = useLocation();
    const { teamProfileUrl, seasonId } = useParams();
    const { setActiveSeason, globalDefaultSeason } = useAppContext();

    const [profile, setProfile] = useState<TeamProfileDetailsDto | null>(null);
    const [errorCode, setErrorCode] = useState<number | null>(null);
    const [isLoading, setIsLoading] = useState(true);

    const [activeTab, setActiveTab] = useState<string>(seasonId || 'profile');
    // Below Mantine's `xs` breakpoint the profile header stacks vertically and centers.
    const isMobile = useMediaQuery('(max-width: 35.99em)');

    useEffect(() => {
        if (seasonId) {
            setActiveSeason(seasonId);
        }

        return () => {
            setActiveSeason(globalDefaultSeason);
        };
    }, [seasonId, setActiveSeason, globalDefaultSeason]);

    useEffect(() => {
        const urlTab = seasonId || 'profile';
        if (activeTab !== urlTab) {
            setActiveTab(urlTab);
        }
    }, [seasonId]);

    useEffect(() => {
        setProfile(null);
        setErrorCode(null);
        setIsLoading(true);
        if (!teamProfileUrl) return;

        // Hook this up to your generated API client method!
        client.api.getTeamProfileDetails(teamProfileUrl)
            .then((res) => {
                setProfile(res.data);
                setIsLoading(false);
            })
            .catch((error) => {
                const status = error.response?.status || 500;

                setErrorCode(status);
                setIsLoading(false);
            });
    }, [teamProfileUrl]);

    useDocumentTitle(t('app.team_profile.detail.doc_title', {profileName: profile?.profileName || ''}))

    const tabItems = useMemo<SwipeableTabItem[]>(() => {
        if (!profile) return [];

        // Sort seasons descending (newest first)
        const sortedSeasons = [...profile.seasons].sort((a, b) =>
            dayjs(b.season.startYear).diff(dayjs(a.season.startYear))
        );

        // Grab the most recent season to show their current city/institution
        const latestSeason = sortedSeasons[0];

        // TODO: Extract into a seperate component
        const teamProfileTab = (
            <Paper shadow="md" radius="lg" p={{ base: 'md', sm: 'xl' }} mb="xl" withBorder>
                <Flex direction={{ base: 'column', xs: 'row' }} align={{ base: 'center', xs: 'flex-start' }} gap="md" style={{ flex: 1 }}>
                    <ProfileAvatar
                        avatarUrl={profile.avatarUrl}
                        size={120}
                        radius="50%"
                        color="initials"
                    />

                    <Stack gap="xs" miw={0} align={isMobile ? 'center' : undefined} ta={{ base: 'center', xs: 'left' }} style={{ flex: 1 }}>
                        <Group justify="space-between" w="100%" align="flex-start" wrap="wrap">
                            <Title order={1}>{profile.profileName}</Title>
                            <FollowButton target={{ kind: 'profile', profileUrl: profile.profileUrl, name: profile.profileName }} />
                        </Group>

                        {latestSeason && (
                            <Group gap={isMobile ? 'xs' : 'xl'} c="dimmed" mt="xs" justify={isMobile ? 'center' : undefined}>
                                <Group gap="xs" justify="center">
                                    <IconBuildingBank size={18} />
                                    <Text size="sm">{latestSeason.institution}</Text>
                                </Group>
                                <Group gap="xs" justify="center">
                                    <IconMapPin size={18} />
                                    <Text size="sm">{latestSeason.city}, {latestSeason.country}</Text>
                                </Group>
                            </Group>
                        )}

                        {/* A fun little summary stat */}
                        <Group gap="xs" justify={isMobile ? 'center' : undefined}>
                            <ThemeIcon variant={"light"} color={"blue"} radius="md">
                                <IconCalendarStats size={16} opacity={0.6} />
                            </ThemeIcon>
                            <Text size="sm" fw={500}>{t("app.team_profile.detail.seasons_on_record", {count: profile.seasons.length})}</Text>
                        </Group>
                    </Stack>
                </Flex>
            </Paper>
        );

        return [
            {
                value: 'profile',
                label: t('app.team_profile.detail.profile_tab'),
                content: teamProfileTab
            },
            ...sortedSeasons.map((season) => ({
                value: season.season.id,
                label: `${season.season.id} (${season.season.name})`,
                content: <SeasonTeamDetails teamDetails={season} hideSeasonBadge={true} hideFollowButton={true} />
            })),
        ];
    }, [profile, t, isMobile]);

    const handleTabChange = (newTab: string | null) => {
        if (!newTab) return;

        // Update the UI instantly so Embla can animate without stuttering
        setActiveTab(newTab);

        if (newTab === 'profile') {
            setActiveSeason(globalDefaultSeason);
        } else {
            setActiveSeason(newTab);
        }

        const nextUrl = newTab === 'profile'
            ? `/${teamProfileUrl}`
            : `/${teamProfileUrl}/${newTab}`;

        window.history.replaceState(null, '', nextUrl);
    };

    const handleBackNavigation = () => {
        navigateBack(location, navigate, getCompetitionsListLink())
    }


    if (isLoading) return <Center h="50vh"><Loader /></Center>;

    if (errorCode === 404) {
        return <NotFoundPage handleBackNavigation={handleBackNavigation} />;
    }

    // Catch 500s, 502s, network timeouts, etc.
    if (errorCode || !profile) {
        return <ServerErrorPage handleBackNavigation={handleBackNavigation} />;
    }

    return (
        <Container size="xl" py="xl">
            <NavigateBackButton handleBackNavigation={handleBackNavigation} />

            <SwipeableTabs value={activeTab} onChange={handleTabChange} items={tabItems} />
        </Container>
    );
};