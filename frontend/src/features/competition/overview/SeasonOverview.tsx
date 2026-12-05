import {useEffect, useMemo, useState} from 'react';
import {useLocation, useNavigate, useParams, useSearchParams} from 'react-router-dom';
import {
    Box,
    Button,
    Center,
    Chip,
    Container,
    Group,
    Loader,
    Modal,
    Paper,
    SegmentedControl,
    Select,
    SimpleGrid,
    Stack,
    Switch,
    Text,
    Title,
    Tooltip,
    TooltipGroup
} from '@mantine/core';
import {IconBell, IconBellRinging, IconCalendar, IconLayoutGrid, IconList, IconTag} from '@tabler/icons-react';
import {useTranslation} from 'react-i18next';
import {useDisclosure, useDocumentTitle, useSessionStorage} from '@mantine/hooks';
import {notifications as toasts} from '@mantine/notifications';
import dayjs from 'dayjs';
import {CompetitionCard} from "../common/CompetitionCard.tsx";
import {CompetitionsTable} from "../common/CompetitionsTable.tsx";
import {client} from "../../../api.ts";
import {NotFoundPage} from "../../error/NotFoundPage.tsx";
import {ServerErrorPage} from "../../error/ServerErrorPage.tsx";
import {getCompetitionsListLink, navigateBack} from "../../../utils/routingUtils.ts";
import {CompetitionType, type NewEventAlertDto} from "../../../api/generated.ts";
import {SeasonBadge} from "../../common/season/SeasonBadge.tsx";
import {useAppContext} from "../../../hooks/AppContext.tsx";
import {useAuth} from "../../auth/AuthContext.tsx";
import {useMemoryState} from "../../../utils/memoryUtils.ts";
import {CountryFlag} from "../../common/CountryFlag.tsx";
import {useFollows} from "../../follows/FollowsContext.tsx";

const STAGES = [CompetitionType.REGIONAL, CompetitionType.QUALIFICATION, CompetitionType.FINAL];
const COUNTRIES = ['DE', 'AT', 'CH'] as const;

export const SeasonOverview = () => {
    const { seasonId } = useParams<{ seasonId: string }>();
    const { t } = useTranslation();
    const navigate = useNavigate();
    const location = useLocation();
    const { isAuthenticated } = useAuth();
    const {
        getSeasonDto,
        activeSeason,
        setActiveSeason,
        globalDefaultSeason,
        availableSeasonIds,
        seasonsLoaded
    } = useAppContext();

    // Data State
    const [competitions, setCompetitions] = useState<any[]>([]);
    const [errorCode, setErrorCode] = useState<number | null>(null);
    const [isLoading, setIsLoading] = useState(true);
    // View & Filter State
    const [viewMode, setViewMode] = useSessionStorage<'grid' | 'table'>({
        key: 'season-overview-view-mode',
        defaultValue: 'grid',
    });
    const [sortBy, setSortBy] = useMemoryState<string>(`season-overview-sort`, 'date');
    const [countryFilter, setCountryFilter] = useMemoryState<string>(`season-overview-filter-country`,'ALL');
    const [typeFilter, setTypeFilter] = useMemoryState<string>(`season-overview-filter-type`,'ALL');
    const [followedOnly, setFollowedOnly] = useMemoryState<boolean>(`season-overview-filter-followed`, false);
    const { enabled: followsEnabled, isFollowingCompetition } = useFollows();

    // Deep links (e.g. from a NEW_EVENT summary notification) can preset the filters via query params.
    const [searchParams, setSearchParams] = useSearchParams();
    useEffect(() => {
        const country = searchParams.get('country');
        const stage = searchParams.get('type');
        if (!country && !stage) return;
        if (country) setCountryFilter(country);
        if (stage) setTypeFilter(stage);
        const next = new URLSearchParams(searchParams);
        next.delete('country');
        next.delete('type');
        setSearchParams(next, { replace: true });
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, []);

    const [notifyModalOpened, { open: openNotifyModal, close: closeNotifyModal }] = useDisclosure(false);
    // The persisted rule (null until loaded / when unavailable) vs. the draft edited inside the modal.
    const [savedAlert, setSavedAlert] = useState<NewEventAlertDto | null>(null);
    const [notifyAlert, setNotifyAlert] = useState<{ enabled: boolean; countries: string[]; stages: string[] } | null>(null);
    const [notifySaving, setNotifySaving] = useState<'save' | 'delete' | null>(null);
    const alertActive = !!savedAlert?.enabled;

    useEffect(() => {
        if (!followsEnabled) {
            setSavedAlert(null);
            return;
        }
        let cancelled = false;
        client.api.getNewEventAlert()
            .then(({ data }) => { if (!cancelled) setSavedAlert(data); })
            .catch(() => { if (!cancelled) setSavedAlert(null); });
        return () => { cancelled = true; };
    }, [followsEnabled]);

    const onNotifyMeClick = async () => {
        if (!isAuthenticated) {
            navigate('/login', { state: { from: location } });
            return;
        }
        if (!followsEnabled) {
            navigate('/complete-profile');
            return;
        }
        // Re-fetch so a change made on the settings page (or another tab) is reflected.
        let current = savedAlert;
        try {
            current = (await client.api.getNewEventAlert()).data;
            setSavedAlert(current);
        } catch {
            // Fall back to the last known state.
        }
        setNotifyAlert(current?.enabled
            ? { enabled: true, countries: current.countries ?? [], stages: current.stages ?? [] }
            : {
                enabled: true,
                countries: countryFilter === 'ALL' ? [] : [countryFilter],
                stages: typeFilter === 'ALL' ? [] : [typeFilter],
            });
        openNotifyModal();
    };

    const persistNotifyAlert = async (next: NewEventAlertDto, mode: 'save' | 'delete') => {
        setNotifySaving(mode);
        try {
            const { data } = await client.api.updateNewEventAlert(next);
            setSavedAlert(data);
            toasts.show({
                color: 'green',
                message: t(mode === 'save'
                    ? 'app.competition.overview.notify_modal.save_success'
                    : 'app.competition.overview.notify_modal.delete_success'),
            });
            closeNotifyModal();
        } catch {
            toasts.show({ color: 'red', message: t('app.competition.overview.notify_modal.save_error') });
        } finally {
            setNotifySaving(null);
        }
    };

    const saveNotifyAlert = () => {
        if (notifyAlert) void persistNotifyAlert({ ...notifyAlert, enabled: true }, 'save');
    };

    const deleteNotifyAlert = () => {
        void persistNotifyAlert({ enabled: false, countries: [], stages: [] }, 'delete');
    };

    useEffect(() => {
        // If there is a seasonId in the URL, tell the global context about it
        if (seasonId) {
            setActiveSeason(seasonId);
        }

        // Cleanup: When the user leaves the Season Overview pages entirely,
        // revert the global context back to the default (e.g. for the home page)
        return () => {
            setActiveSeason(globalDefaultSeason);
        };
    }, [seasonId, setActiveSeason, globalDefaultSeason]);

    useEffect(() => {
        if (seasonsLoaded && !seasonId && activeSeason) {
            navigate(`/competitions/${activeSeason}`, { replace: true });
        }
    }, [seasonId, activeSeason, seasonsLoaded, navigate]);

    // Determine target season ID safely
    const targetSeasonId = seasonId || activeSeason;

    // Derived Season DTO from context (will compute correctly once seasonsLoaded is true)
    const season = useMemo(() => {
        return getSeasonDto(targetSeasonId);
    }, [targetSeasonId, seasonsLoaded, getSeasonDto]);

    useDocumentTitle(t('app.competition.overview.doc_title', { seasonId: season.id, seasonName: season.name}));

    // Fetch Competitions whenever the targeted season changes
    useEffect(() => {
        if (!targetSeasonId) return;
        setIsLoading(true);

        client.api.getCompetitionsForSeason(targetSeasonId)
            .then(res => {
                setCompetitions(res.data);
                setErrorCode(null);
            })
            .catch(error => {
                setErrorCode(error.response?.status || 500);
            })
            .finally(() => {
                setIsLoading(false);
            });
    }, [targetSeasonId]);

    // 1. Filter and 2. Sort the data
    const processedCompetitions = useMemo(() => {
        let result = [...competitions];

        // Apply Country Filter
        if (countryFilter !== 'ALL') {
            result = result.filter(comp => comp.country === countryFilter);
        }

        // Apply Type Filter
        if (typeFilter !== 'ALL') {
            result = result.filter(comp => comp.type === typeFilter);
        }

        // Apply Followed Filter
        if (followedOnly && followsEnabled) {
            result = result.filter(comp => isFollowingCompetition(comp.id));
        }

        // Apply Sorting
        result.sort((a, b) => {
            if (sortBy === 'date') {
                if (!a.date) return 1;
                if (!b.date) return -1;
                return dayjs(a.date).valueOf() - dayjs(b.date).valueOf();
            } else if (sortBy === 'name') {
                return a.name.localeCompare(b.name);
            }
            return 0;
        });

        return result;
    }, [competitions, countryFilter, typeFilter, sortBy, followedOnly, followsEnabled, isFollowingCompetition]);

    const handleBackNavigation = () => {
        navigateBack(location, navigate, getCompetitionsListLink(seasonId))
    };

    if (isLoading) {
        return <Center py="xl"><Loader /></Center>;
    }

    if (errorCode === 404) {
        return <NotFoundPage handleBackNavigation={handleBackNavigation} />;
    }

    // Catch 500s, 502s, network timeouts, etc.
    if (errorCode) {
        return <ServerErrorPage handleBackNavigation={handleBackNavigation} />;
    }

    return (
        <Container size="xl" py="xl">
            <Stack gap="xl">
                <Group justify="space-between" align="flex-end" mb="md">
                    <Box>
                        <SeasonBadge season={season}/>
                        <Title order={2}>{t('app.competition.overview.title')}</Title>
                        <Text c="dimmed">
                            {t('app.competition.overview.eventsFound', { count: processedCompetitions.length })}
                        </Text>
                    </Box>

                    {/* Dropdown to change the active season via URL routing */}
                    <Select
                        label={t('app.competition.overview.selectSeason') || "Season"}
                        value={targetSeasonId}
                        onChange={(nextSeason) => {
                            if (nextSeason) {
                                navigate(`/competitions/${nextSeason}`); // Adjust this path match to your router setup
                            }
                        }}
                        data={availableSeasonIds.map(id => ({ value: id, label: id }))}
                        w={150}
                    />
                </Group>

                {/* CONTROL BAR */}
                <Paper withBorder p="sm" radius="md" bg="var(--mantine-color-body)">
                    <Group justify="space-between" align="center" gap="md">

                        {/* Left: View Toggle & Sorting */}
                        <Group gap="sm">
                            <TooltipGroup openDelay={500} closeDelay={100}>
                                <SegmentedControl
                                    value={viewMode}
                                    onChange={(val) => setViewMode(val as 'grid' | 'table')}
                                    styles={{ label: { padding: 0 } }}
                                    data={[
                                        {
                                            value: 'grid',
                                            label: (
                                                <Tooltip label={t("app.competition.previous.tooltip.grid") || 'Grid'}>
                                                    <Box px="xs" py="calc(var(--mantine-spacing-xs) / 2)" style={{ display: 'flex', alignItems: 'center' }}>
                                                        <IconLayoutGrid size={18} />
                                                    </Box>
                                                </Tooltip>
                                            )
                                        },
                                        {
                                            value: 'table',
                                            label: (
                                                <Tooltip label={t("app.competition.previous.tooltip.table") || 'Table'}>
                                                    <Box px="xs" py="calc(var(--mantine-spacing-xs) / 2)" style={{ display: 'flex', alignItems: 'center' }}>
                                                        <IconList size={18} />
                                                    </Box>
                                                </Tooltip>
                                            )
                                        },
                                    ]}
                                />
                            </TooltipGroup>

                            <Select
                                value={sortBy}
                                onChange={(val) => setSortBy(val || 'date')}
                                data={[
                                    { value: 'date', label: t('app.competition.overview.sort.date')},
                                    { value: 'name', label: t('app.competition.overview.sort.name')},
                                ]}
                                leftSection={sortBy === 'date' ? <IconCalendar size={16} /> : <IconTag size={16} />}
                                w={160}
                            />

                            {followsEnabled && (
                                <Switch
                                    label={t('app.competition.overview.followed_only')}
                                    checked={followedOnly}
                                    onChange={(e) => setFollowedOnly(e.currentTarget.checked)}
                                />
                            )}

                            <Button
                                variant={alertActive ? 'filled' : 'light'}
                                color={alertActive ? 'blue' : 'gray'}
                                size="sm"
                                leftSection={alertActive ? <IconBellRinging size={16} /> : <IconBell size={16} />}
                                onClick={() => void onNotifyMeClick()}
                            >
                                {t(alertActive ? 'app.competition.overview.notify_active' : 'app.competition.overview.notify_me')}
                            </Button>
                        </Group>

                        {/* Right: Quick Filters */}
                        <Group gap="sm">
                            <SegmentedControl
                                value={countryFilter}
                                onChange={setCountryFilter}
                                data={[
                                    { label: t('app.competition.overview.filter.all'), value: 'ALL' },
                                    ...(['DE', 'AT', 'CH'] as const).map(country => ({
                                        value: country,
                                        label: (
                                            <Group gap={6} wrap="nowrap" justify="center">
                                                <CountryFlag country={country} />
                                                {country}
                                            </Group>
                                        ),
                                    })),
                                ]}
                            />
                            <SegmentedControl
                                value={typeFilter}
                                onChange={setTypeFilter}
                                data={[
                                    { label: t('app.competition.overview.filter.all'), value: 'ALL' },
                                    { label: t('app.competition.overview.filter.regional'), value: CompetitionType.REGIONAL },
                                    { label: t('app.competition.overview.filter.qualification'), value: CompetitionType.QUALIFICATION },
                                    { label: t('app.competition.overview.filter.final'), value: CompetitionType.FINAL },
                                ]}
                            />
                        </Group>
                    </Group>
                </Paper>

                {/* RENDER VIEW */}
                {processedCompetitions.length === 0 ? (
                    <Center py="xl">
                        <Text c="dimmed">{t('app.competition.overview.noResults')}</Text>
                    </Center>
                ) : (
                    <>
                        {viewMode === 'grid' ? (
                            <SimpleGrid cols={{ base: 1, sm: 2, lg: 3 }} spacing="md">
                                {processedCompetitions.map((comp) => (
                                    <CompetitionCard key={comp.id} competition={comp} />
                                ))}
                            </SimpleGrid>
                        ) : (
                            <Box style={{ overflowX: 'auto' }}>
                                <CompetitionsTable competitions={processedCompetitions} />
                            </Box>
                        )}
                    </>
                )}
            </Stack>

            <Modal
                opened={notifyModalOpened}
                onClose={closeNotifyModal}
                title={t('app.competition.overview.notify_modal.title')}
            >
                {notifyAlert && (
                    <Stack gap="md">
                        <Text size="sm" c="dimmed">{t('app.competition.overview.notify_modal.description')}</Text>

                        <Stack gap="xs">
                            <Text size="sm" fw={500}>{t('app.competition.overview.notify_modal.countries_label')}</Text>
                            <Chip.Group
                                multiple
                                value={notifyAlert.countries}
                                onChange={(countries) => setNotifyAlert({ ...notifyAlert, countries })}
                            >
                                <Group gap="xs">
                                    {COUNTRIES.map((country) => (
                                        <Chip key={country} value={country}>{country}</Chip>
                                    ))}
                                </Group>
                            </Chip.Group>
                            {notifyAlert.countries.length === 0 && (
                                <Text size="xs" c="dimmed">{t('app.competition.overview.notify_modal.countries_all')}</Text>
                            )}
                        </Stack>

                        <Stack gap="xs">
                            <Text size="sm" fw={500}>{t('app.competition.overview.notify_modal.stages_label')}</Text>
                            <Chip.Group
                                multiple
                                value={notifyAlert.stages}
                                onChange={(stages) => setNotifyAlert({ ...notifyAlert, stages })}
                            >
                                <Group gap="xs">
                                    {STAGES.map((stage) => (
                                        <Chip key={stage} value={stage}>
                                            {t(`app.competition.overview.notify_modal.stages.${stage}` as const)}
                                        </Chip>
                                    ))}
                                </Group>
                            </Chip.Group>
                            {notifyAlert.stages.length === 0 && (
                                <Text size="xs" c="dimmed">{t('app.competition.overview.notify_modal.stages_all')}</Text>
                            )}
                        </Stack>

                        <Group justify="space-between">
                            {alertActive ? (
                                <Button
                                    variant="subtle"
                                    color="red"
                                    onClick={deleteNotifyAlert}
                                    loading={notifySaving === 'delete'}
                                    disabled={notifySaving === 'save'}
                                >
                                    {t('app.competition.overview.notify_modal.delete')}
                                </Button>
                            ) : <span />}
                            <Group gap="xs">
                                <Button variant="subtle" onClick={closeNotifyModal} disabled={notifySaving !== null}>
                                    {t('app.competition.overview.notify_modal.cancel')}
                                </Button>
                                <Button
                                    onClick={saveNotifyAlert}
                                    loading={notifySaving === 'save'}
                                    disabled={notifySaving === 'delete'}
                                >
                                    {t('app.competition.overview.notify_modal.save')}
                                </Button>
                            </Group>
                        </Group>
                    </Stack>
                )}
            </Modal>
        </Container>
    );
};