package city.bengaluru.mapviewer;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Bundle;
import android.os.Looper;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailabilityLight;
import com.google.android.gms.common.api.ResolvableApiException;
import com.google.android.gms.common.api.Status;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.LocationSettingsRequest;
import com.google.android.gms.location.LocationSettingsResponse;
import com.google.android.gms.location.LocationSettingsStatusCodes;
import com.google.android.gms.location.SettingsClient;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.google.android.gms.tasks.Tasks;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MapLocationSettingsTest {
    public static class Host extends MapLocationSettingsActivity {
        boolean permission = true;
        boolean pending;
        int launches;
        int requestCode = -1;
        final List<Boolean> answers = new ArrayList<>();

        @Override protected boolean hasLocation() { return permission; }
        @Override protected boolean hasPendingMapRequest() { return pending; }
        @Override protected void answerLocation(boolean allowed) {
            pending = false;
            answers.add(allowed);
        }
        @Override public void startIntentSenderForResult(IntentSender sender, int code, Intent fillIn,
                int mask, int values, int extraFlags, Bundle options) {
            launches++;
            requestCode = code;
        }
        void locate() {
            pending = true;
            checkMapLocationSettings();
        }
        void choose(int code) {
            assertTrue("Resolution should have been launched", requestCode >= 0);
            super.onActivityResult(requestCode, code, null);
            idle();
        }
    }

    private final SettingsClient client = mock(SettingsClient.class);
    private final LocationSettingsResponse ready = mock(LocationSettingsResponse.class);
    private MockedStatic<LocationServices> services;
    private MockedStatic<GoogleApiAvailabilityLight> playServices;
    private ActivityController<Host> controller;
    private Host host;

    private static void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    @Before public void setUp() {
        GoogleApiAvailabilityLight availability = mock(GoogleApiAvailabilityLight.class);
        playServices = mockStatic(GoogleApiAvailabilityLight.class);
        playServices.when(GoogleApiAvailabilityLight::getInstance).thenReturn(availability);
        when(availability.isGooglePlayServicesAvailable(any())).thenReturn(ConnectionResult.SUCCESS);
        services = mockStatic(LocationServices.class);
        services.when(() -> LocationServices.getSettingsClient(any(Activity.class))).thenReturn(client);
        when(client.isGoogleLocationAccuracyEnabled()).thenReturn(Tasks.forResult(true));
        controller = Robolectric.buildActivity(Host.class).setup();
        host = controller.get();
    }

    @After public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
        if (services != null) services.close();
        if (playServices != null) playServices.close();
    }

    private Task<LocationSettingsResponse> needsResolution() {
        PendingIntent prompt = PendingIntent.getActivity(host, 0, new Intent("test.LOCATION_SETTINGS"),
                PendingIntent.FLAG_IMMUTABLE);
        return Tasks.forException(new ResolvableApiException(
                new Status(LocationSettingsStatusCodes.RESOLUTION_REQUIRED, "Location is off", prompt)));
    }

    @Test public void alreadyEnabledGrantsTheMapRequest() {
        when(client.checkLocationSettings(any())).thenReturn(Tasks.forResult(ready));
        host.locate();
        idle();
        assertEquals(List.of(true), host.answers);
        assertEquals(0, host.launches);
    }

    @Test public void acceptingRechecksSettingsAndStartsTheWaitingRequest() {
        when(client.checkLocationSettings(any())).thenReturn(needsResolution()).thenReturn(Tasks.forResult(ready));
        host.locate();
        host.locate();
        idle();
        assertEquals(1, host.launches);
        assertTrue(host.answers.isEmpty());
        host.choose(Activity.RESULT_OK);
        assertEquals(List.of(true), host.answers);
        assertEquals(1, host.launches);
    }

    @Test public void cancelKeepsLocationOffAndAnExplicitRetryCanSucceed() {
        when(client.checkLocationSettings(any())).thenReturn(needsResolution()).thenReturn(Tasks.forResult(ready));
        host.locate();
        idle();
        host.choose(Activity.RESULT_CANCELED);
        assertEquals(List.of(false), host.answers);
        verify(client, times(1)).checkLocationSettings(any());
        host.locate();
        idle();
        assertEquals(List.of(false, true), host.answers);
        assertEquals(1, host.launches);
    }

    @Test public void acceptingWithoutASettingsChangeDoesNotReopenTheDialog() {
        when(client.checkLocationSettings(any())).thenReturn(needsResolution());
        host.locate();
        idle();
        host.choose(Activity.RESULT_OK);
        assertEquals(List.of(false), host.answers);
        assertEquals(1, host.launches);
    }

    @Test public void acceptingAfterPermissionWasRevokedDoesNotGrantThePage() {
        when(client.checkLocationSettings(any())).thenReturn(needsResolution());
        host.locate();
        idle();
        host.permission = false;
        host.choose(Activity.RESULT_OK);
        assertEquals(List.of(false), host.answers);
    }

    @Test public void gpsAloneIsAllowedWhenHardwareGpsIsOn() {
        // checkLocationSettings succeeded (hardware GPS enabled), so grant the map request even
        // though Google's separate accuracy switch is off.
        when(client.checkLocationSettings(any())).thenReturn(Tasks.forResult(ready));
        when(client.isGoogleLocationAccuracyEnabled()).thenReturn(Tasks.forResult(false));
        host.locate();
        idle();
        assertEquals(List.of(true), host.answers);
        assertEquals(0, host.launches);
    }

    @Test public void unresolvableFailureReturnsToBrowsing() {
        when(client.checkLocationSettings(any())).thenReturn(Tasks.forException(new IllegalStateException("Unavailable")));
        host.locate();
        idle();
        assertEquals(List.of(false), host.answers);
        assertEquals(0, host.launches);
    }

    @Test public void abandonedPageDoesNotReceiveALateResult() {
        TaskCompletionSource<LocationSettingsResponse> delayed = new TaskCompletionSource<>();
        when(client.checkLocationSettings(any(LocationSettingsRequest.class))).thenReturn(delayed.getTask());
        host.locate();
        host.pending = false;
        host.clearMapSettingsCheck();
        delayed.setResult(ready);
        idle();
        assertTrue(host.answers.isEmpty());
        assertEquals(0, host.launches);
    }
}
