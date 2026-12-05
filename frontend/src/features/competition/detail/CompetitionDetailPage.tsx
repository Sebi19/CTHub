import {useEffect, useMemo, useRef, useState} from 'react';
import {Link, useLocation, useNavigate, useParams, useSearchParams} from 'react-router-dom';
import {
    Alert,
    Anchor,
    Box,
    Button,
    Card,
    Center,
    Container,
    Group,
    Loader,
    SimpleGrid,
    Stack,
    Text,
    Title
} from '@mantine/core';
import {
    IconArrowRight,
    IconCalendar,
    IconExternalLink,
    IconInfoCircle,
    IconMapPin,
    IconRobot,
    IconSitemap,
    IconTicket,
    IconTrophy,
    IconUser,
    IconUsers
} from '@tabler/icons-react';

// Import our new tab components
import {type CompetitionDetailDto, CompetitionType} from "../../../api/generated.ts";
import {client} from "../../../api.ts";
import {CompetitionTeamsTab} from "./CompetitionTeamsTab.tsx";
import {useTranslation} from "react-i18next";
import {CompetitionRobotGameTab} from "./CompetitionRobotGameTab.tsx";
import {CompetitionAwardsTab} from "./CompetitionAwardsTab.tsx";
import {useDocumentTitle, useSessionStorage} from "@mantine/hooks";
import {CompetitionPreviousTab} from "./CompetitionPreviousTab.tsx";
import {getCompetitionTypeColor, getFormattedCompetitionDate} from "../../../utils/competitionUtils.ts";
import {
    getCompetitionLink,
    getCompetitionPath,
    getCompetitionsListLink,
    navigateBack,
    safeDecode
} from "../../../utils/routingUtils.ts";
import {SeasonBadge} from '../../common/season/SeasonBadge.tsx';
import {CompetitionTypeBadge} from "../../common/competition/CompetitionTypeBadge.tsx";
import {type SwipeableTabItem, SwipeableTabs} from "../../common/layout/SwipeableTabs.tsx";
import {NotFoundPage} from "../../error/NotFoundPage.tsx";
import {ServerErrorPage} from "../../error/ServerErrorPage.tsx";
import {NavigateBackButton} from "../../common/navigation/NavigateBackButton.tsx";
import {useAppContext} from "../../../hooks/AppContext.tsx";
import {CountryBadge} from "../../common/CountryBadge.tsx";
import {FollowButton} from "../../follows/FollowButton.tsx";

export const CompetitionDetailPage = () => {
    const { seasonId, urlPart } = useParams();
    const { setActiveSeason, globalDefaultSeason } = useAppContext();
    const navigate = useNavigate();
    const location = useLocation();
    const { i18n, t } = useTranslation();

    const [competition, setCompetition] = useState<CompetitionDetailDto | null>(null);
    const [errorCode, setErrorCode] = useState<number | null>(null);
    const [isLoading, setIsLoading] = useState(true);
    const loadedCompetitionRef = useRef<CompetitionDetailDto | null>(null);

    useEffect(() => {
        if (seasonId) {
            setActiveSeason(seasonId);
        }

        return () => {
            setActiveSeason(globalDefaultSeason);
        };
    }, [seasonId, setActiveSeason, globalDefaultSeason]);

    const teamCount = useMemo(() => {
        if (!competition) return 0;
        const length = competition.registeredTeams?.length || 0;
        if (length > 0) return length;
        return competition.registeredTeamCount;
    }, [competition]);

    useDocumentTitle(t('app.competition.detail.doc_title', {competitionName: competition?.name || '', seasonId: competition?.season.id || ''}))

    const tabItems = useMemo<SwipeableTabItem[]>(() => {
        if (!competition) return [];

        const items: SwipeableTabItem[] = [
            {
                value: 'teams',
                label: t('app.competition.detail.tabs.teams', { teamCount }),
                Icon: IconUsers,
                content: <CompetitionTeamsTab competition={competition} />
            }
        ];

        if (competition.results) {
            items.push({
                value: 'awards',
                label: t('app.competition.detail.tabs.awards'),
                Icon: IconTrophy,
                content: <CompetitionAwardsTab competition={competition} />
            });
            items.push({
                value: 'robot-game',
                label: t('app.competition.detail.tabs.robotgame'),
                Icon: IconRobot,
                content: <CompetitionRobotGameTab competition={competition} />
            });
        }

        if (competition.previousCompetitions?.length) {
            items.push({
                value: 'previous-competitions',
                label: t('app.competition.detail.tabs.previous_competitions', { context: competition.type, competitionCount: competition.previousCompetitions.length }),
                Icon: IconSitemap,
                content: <CompetitionPreviousTab competition={competition} />
            });
        }

        return items;
    }, [competition, t, teamCount]);

    const [activeTab, setActiveTab] = useSessionStorage<string | null>({
        key: `competition-tab-${seasonId}-${urlPart}`,
        defaultValue: null,
    });

    const [searchParams, setSearchParams] = useSearchParams();

    // Notification links (and other deep links) can append `?tab=...` to pick a tab; once the tabs
    // are known, honour it once and strip it from the URL so it doesn't stick around on navigation.
    useEffect(() => {
        const requestedTab = searchParams.get('tab');
        if (!requestedTab || tabItems.length === 0) return;
        if (tabItems.some((item) => item.value === requestedTab)) {
            setActiveTab(requestedTab);
        }
        setSearchParams((params) => {
            params.delete('tab');
            return params;
        }, { replace: true });
    }, [searchParams, setSearchParams, setActiveTab, tabItems]);

    const currentTab = activeTab || (competition?.results ? 'awards' : 'teams');

    const officialUrl = `https://www.first-lego-league.org/${i18n.resolvedLanguage}/challenge-${seasonId}/${competition?.urlPart ?? urlPart}`;

    const flowUrl = `https://flow.hands-on-technology.org/${competition?.slug}`;

    const filteredLinks = useMemo(() => {
        if (!competition) return [];
        return competition.links.filter(link => !link.url.startsWith("https://flow.hands-on-technology.org"));
    }, [competition]);

    const cleanFormattedString = (str: string) => {
        if (!str) return '';
        return str
            .split('\n')                  // Split into an array at every newline
            .map((line: string) => line.trim())     // Remove leading/trailing spaces from each line
            .filter(Boolean)              // Drop any lines that are now empty strings
            .join('\n');                  // Stitch it back together with single newlines
    };

    useEffect(() => {
        if (!seasonId || !urlPart) return;
        // Already loaded, we only got here by replacing the URL with the canonical one below.
        const loaded = loadedCompetitionRef.current;
        if (loaded && loaded.season.id === seasonId && loaded.urlPart === urlPart) return;
        setIsLoading(true);
        setErrorCode(null);

        client.api.getCompetitionDetails(seasonId, urlPart)
            .then((res) => {
                loadedCompetitionRef.current = res.data;
                setCompetition(res.data);
                setIsLoading(false);
            })
            .catch((error) => {
                const status = error.response?.status || 500;

                setErrorCode(status);
                setIsLoading(false);
            });
    }, [seasonId, urlPart, t]);

    // Draht-id links (/competition/2026-27/726/...) and outdated title segments are replaced with the
    // canonical URL, e.g. once the competition got a Flow slug.
    useEffect(() => {
        if (!competition || competition.season.id !== seasonId) return;
        const canonicalPath = getCompetitionPath(competition.season.id, competition.urlPart, competition.name);
        if (safeDecode(canonicalPath) !== safeDecode(location.pathname)) {
            navigate(`${canonicalPath}${location.search}${location.hash}`, { replace: true });
        }
    }, [competition, seasonId, location.pathname, location.search, location.hash, navigate]);

    const handleBackNavigation = () => {
        navigateBack(location, navigate, getCompetitionsListLink(seasonId))
    };

    if (isLoading) return <Center h="50vh"><Loader size="lg" /></Center>;

    if (errorCode === 404) {
        return <NotFoundPage handleBackNavigation={handleBackNavigation} />;
    }

    // Catch 500s, 502s, network timeouts, etc.
    if (errorCode || !competition) {
        return <ServerErrorPage handleBackNavigation={handleBackNavigation} />;
    }

    return (
        <Container size="xl" py="xl">
            {/* Top Navigation */}
            <NavigateBackButton handleBackNavigation={handleBackNavigation} />

            {!competition.active && (
                <Alert
                    variant="light"
                    color="red"
                    title={t('app.competition.detail.inactive_title')}
                    icon={<IconInfoCircle/>}
                    mb="xl"
                >
                    {t('app.competition.detail.inactive_message')}
                </Alert>
            )}

            {/* Header Section */}
            <Group justify="space-between" align="flex-start" mb="sm">
                <Box flex={{base: '1 0 100%', xs: '1 1 min-content'}} miw={0}>
                    <Group gap="xs" mb="sm">
                        <SeasonBadge season={competition.season} hideIfActive/>
                        <CompetitionTypeBadge type={competition.type} />
                        <CountryBadge country={competition.country} />
                    </Group>

                    <Title order={1} mb="sm">{competition.name}</Title>

                    <SimpleGrid cols={{base: 1, sm: 2, md: 3}} spacing="md" mb="sm"
                                w={{base: '100%', xs: 'fit-content'}}>

                        {/* Date Card */}
                        <Card withBorder radius="md" p="md" bg="transparent">
                            <Group gap="xs" mb="xs" c="dimmed">
                                <IconCalendar size={20}/>
                                <Text fw={500}>{t('app.competition.detail.date')}</Text>
                            </Group>
                                <Text>{getFormattedCompetitionDate(competition)}</Text>
                        </Card>

                        {/* Location Card */}
                        {competition.location && (
                            <Card withBorder radius="md" p="md" bg="transparent">
                                <Group gap="xs" mb="xs" c="dimmed">
                                    <IconMapPin size={20}/>
                                    <Text fw={500}>{t('app.competition.detail.location')}</Text>
                                </Group>
                                <Text style={{whiteSpace: 'pre-line'}}>
                                    {cleanFormattedString(competition.location)}
                                </Text>
                            </Card>
                        )}

                        {/* Contact Card */}
                        {competition.contactInfo && (competition.contactInfo.contactName || competition.contactInfo.contactEmail) && (
                            <Card withBorder radius="md" p="md" bg="transparent">
                                <Group gap="xs" mb="xs" c="dimmed">
                                    <IconUser size={20}/>
                                    <Text fw={500}>{t('app.competition.detail.contact')}</Text>
                                </Group>
                                <Stack gap={0}>
                                    {competition.contactInfo.contactName && (
                                        <Text
                                            style={{whiteSpace: 'pre-line'}}>{cleanFormattedString(competition.contactInfo.contactName)}</Text>
                                    )}
                                    {competition.contactInfo.contactEmail && (
                                        <Anchor href={`mailto:${competition.contactInfo.contactEmail}`} size="sm">
                                            {competition.contactInfo.contactEmail}
                                        </Anchor>
                                    )}
                                </Stack>
                            </Card>
                        )}

                        {/* Qualification Card */}
                        {competition.qualificationSpots != null && competition.type != CompetitionType.FINAL && (
                            <Card withBorder radius="md" p="md" bg="transparent">
                                <Group gap="xs" mb="xs" c="dimmed">
                                    <IconTicket size={20}/>
                                    <Text fw={500}>{t('app.competition.detail.qualification')}</Text>
                                </Group>
                                {competition.nextCompetition ? (
                                    <Stack gap={0}>
                                        <Text>{t('app.competition.detail.qualification_spots_for', {count: competition.qualificationSpots})}</Text>
                                        <Anchor component={Link} to={getCompetitionLink(competition.nextCompetition)} size="sm">
                                            {competition.nextCompetition.name}
                                        </Anchor>
                                    </Stack>
                                ) : (
                                    <Text>{t('app.competition.detail.qualification_spots', {count: competition.qualificationSpots})}</Text>
                                )}
                            </Card>
                        )}
                    </SimpleGrid>
                </Box>

                {/* External Links */}
                <Stack
                    gap={8}
                    pos="sticky"
                    top={80}
                    flex={{base: '1', xs: 'initial'}}
                    style={{zIndex: 10}}
                    mb="sm"
                >
                    <FollowButton target={{ kind: 'competition', id: competition.id, name: competition.name }} />

                    {!competition.newApiCompetition && (
                        <Button
                            component="a"
                            href={officialUrl}
                            target="_blank"
                            variant="filled" // Stands out more than the 'light' ones below
                            color={getCompetitionTypeColor(competition.type)} // Optional: theme it to match the badge!
                            rightSection={<IconExternalLink size={16}/>}
                        >
                            {t('app.competition.detail.official_link')}
                        </Button>
                    )}

                    {competition.newApiCompetition && competition.slug && (
                        <Button
                            component="a"
                            href={flowUrl}
                            target="_blank"
                            variant="filled" // Stands out more than the 'light' ones below
                            color={getCompetitionTypeColor(competition.type)} // Optional: theme it to match the badge!
                            rightSection={<IconExternalLink size={16}/>}
                        >
                            {t('app.competition.detail.flow_link')}
                        </Button>
                    )}

                    {filteredLinks.map((link, index) => (
                        <Button
                            key={index}
                            component="a"
                            href={link.url}
                            target="_blank"
                            variant="light"
                            rightSection={<IconExternalLink size={16}/>}
                        >
                            {link.label || link.url}
                        </Button>
                    ))}
                    {competition.nextCompetition && (
                        <Button
                            component={Link}
                            to={getCompetitionLink(competition.nextCompetition)} // Adjust to your actual route!
                            variant="outline"
                            color={getCompetitionTypeColor(competition.nextCompetition.type)}
                            leftSection={<IconArrowRight size={16}/>}
                        >
                            {competition.nextCompetition.name}
                        </Button>
                    )}
                </Stack>
            </Group>

            <SwipeableTabs value={currentTab} onChange={setActiveTab} items={tabItems}/>
        </Container>
    );
};