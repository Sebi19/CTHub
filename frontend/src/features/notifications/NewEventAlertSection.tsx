import { useEffect, useState } from 'react';
import { Center, Chip, Group, Loader, Paper, Stack, Switch, Text, Title } from '@mantine/core';
import { notifications as toasts } from '@mantine/notifications';
import { useTranslation } from 'react-i18next';
import { client } from '../../api.ts';
import { CompetitionType, type NewEventAlertDto } from '../../api/generated.ts';

const STAGES = [CompetitionType.REGIONAL, CompetitionType.QUALIFICATION, CompetitionType.FINAL];
const COUNTRIES = ['DE', 'AT', 'CH'] as const;

/** Settings-page card for the user's new-event alert rule (spec P5). Empty lists mean "all". */
export function NewEventAlertSection() {
    const { t } = useTranslation();

    const [alert, setAlert] = useState<NewEventAlertDto | null>(null);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState(false);
    const [saving, setSaving] = useState(false);

    useEffect(() => {
        let cancelled = false;
        client.api.getNewEventAlert()
            .then(({ data }) => { if (!cancelled) setAlert(data); })
            .catch(() => { if (!cancelled) setError(true); })
            .finally(() => { if (!cancelled) setLoading(false); });
        return () => { cancelled = true; };
    }, []);

    const save = async (next: NewEventAlertDto) => {
        const previous = alert;
        setAlert(next);
        setSaving(true);
        try {
            const { data } = await client.api.updateNewEventAlert(next);
            setAlert(data);
        } catch {
            setAlert(previous);
            toasts.show({ color: 'red', message: t('app.notifications.new_event_alert.save_error') });
        } finally {
            setSaving(false);
        }
    };

    if (loading) {
        return (
            <Paper withBorder radius="md" p="md">
                <Center><Loader size="sm" /></Center>
            </Paper>
        );
    }

    if (error || !alert) {
        return (
            <Paper withBorder radius="md" p="md">
                <Text c="red" size="sm">{t('app.notifications.new_event_alert.load_error')}</Text>
            </Paper>
        );
    }

    return (
        <Paper withBorder radius="md" p="md">
            <Stack gap="md">
                <div>
                    <Title order={4}>{t('app.notifications.new_event_alert.title')}</Title>
                    <Text size="sm" c="dimmed">{t('app.notifications.new_event_alert.description')}</Text>
                </div>

                <Switch
                    label={t('app.notifications.new_event_alert.switch_label')}
                    checked={alert.enabled}
                    disabled={saving}
                    onChange={(e) => void save({ ...alert, enabled: e.currentTarget.checked })}
                />

                <Stack gap="xs">
                    <Text size="sm" fw={500}>{t('app.notifications.new_event_alert.countries_label')}</Text>
                    <Chip.Group
                        multiple
                        value={alert.countries ?? []}
                        onChange={(countries) => void save({ ...alert, countries })}
                    >
                        <Group gap="xs">
                            {COUNTRIES.map((country) => (
                                <Chip key={country} value={country} disabled={saving}>{country}</Chip>
                            ))}
                        </Group>
                    </Chip.Group>
                    {(alert.countries ?? []).length === 0 && (
                        <Text size="xs" c="dimmed">{t('app.notifications.new_event_alert.countries_all')}</Text>
                    )}
                </Stack>

                <Stack gap="xs">
                    <Text size="sm" fw={500}>{t('app.notifications.new_event_alert.stages_label')}</Text>
                    <Chip.Group
                        multiple
                        value={alert.stages ?? []}
                        onChange={(stages) => void save({ ...alert, stages })}
                    >
                        <Group gap="xs">
                            {STAGES.map((stage) => (
                                <Chip key={stage} value={stage} disabled={saving}>
                                    {t(`app.notifications.new_event_alert.stages.${stage}` as const)}
                                </Chip>
                            ))}
                        </Group>
                    </Chip.Group>
                    {(alert.stages ?? []).length === 0 && (
                        <Text size="xs" c="dimmed">{t('app.notifications.new_event_alert.stages_all')}</Text>
                    )}
                </Stack>
            </Stack>
        </Paper>
    );
}
