package city.bengaluru.mapviewer;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.telephony.CellInfo;
import android.telephony.CellInfoLte;
import android.telephony.CellIdentityLte;
import android.telephony.CellSignalStrengthLte;
import android.telephony.TelephonyManager;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CellTowerLocatorTest {

    private Context context;
    private TelephonyManager telephonyManager;

    @Before
    public void setUp() {
        context = mock(Context.class);
        telephonyManager = mock(TelephonyManager.class);
        when(context.getSystemService(Context.TELEPHONY_SERVICE)).thenReturn(telephonyManager);
    }

    @Test
    public void returnsNullWhenTelephonyUnavailable() {
        when(context.getSystemService(Context.TELEPHONY_SERVICE)).thenReturn(null);
        CellTowerLocator locator = new CellTowerLocator(context);
        assertFalse(locator.isTelephonyAvailable());
        assertNull(locator.getServingCell());
    }

    @Test
    public void returnsNullWhenPermissionMissing() {
        when(context.getSystemService(Context.TELEPHONY_SERVICE)).thenReturn(telephonyManager);
        when(context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        CellTowerLocator locator = new CellTowerLocator(context);
        assertFalse(locator.isTelephonyAvailable());
        assertNull(locator.getServingCell());
    }

    @Test
    public void returnsNullWhenNoCells() {
        when(context.getSystemService(Context.TELEPHONY_SERVICE)).thenReturn(telephonyManager);
        when(context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(telephonyManager.getAllCellInfo()).thenReturn(new java.util.ArrayList<>());
        CellTowerLocator locator = new CellTowerLocator(context);
        assertNull(locator.getServingCell());
    }

    @Test
    public void parsesLteServingCell() throws Exception {
        when(context.getSystemService(Context.TELEPHONY_SERVICE)).thenReturn(telephonyManager);
        when(context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        CellInfoLte cellInfo = mock(CellInfoLte.class);
        when(cellInfo.isRegistered()).thenReturn(true);
        CellIdentityLte identity = mock(CellIdentityLte.class);
        when(identity.getMcc()).thenReturn(404);
        when(identity.getMnc()).thenReturn(79);
        when(identity.getTac()).thenReturn(12345);
        when(identity.getCi()).thenReturn(67890);
        when(cellInfo.getCellIdentity()).thenReturn(identity);
        CellSignalStrengthLte signal = mock(CellSignalStrengthLte.class);
        when(signal.getDbm()).thenReturn(-85);
        when(cellInfo.getCellSignalStrength()).thenReturn(signal);

        java.util.List<CellInfo> cells = new java.util.ArrayList<>();
        cells.add(cellInfo);
        when(telephonyManager.getAllCellInfo()).thenReturn(cells);

        CellTowerLocator locator = new CellTowerLocator(context);
        ServingCell cell = locator.getServingCell();
        assertNotNull(cell);
        assertEquals(404, cell.getMcc());
        assertEquals(79, cell.getMnc());
        assertEquals(12345, cell.getLacOrTac());
        assertEquals(67890, cell.getCid());
        assertEquals(-85, cell.getSignalStrengthDbm());
        assertTrue(cell.isRegistered());
    }

    @Test
    public void skipsUnregisteredCells() {
        when(context.getSystemService(Context.TELEPHONY_SERVICE)).thenReturn(telephonyManager);
        when(context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        CellInfoLte cellInfo = mock(CellInfoLte.class);
        when(cellInfo.isRegistered()).thenReturn(false);
        java.util.List<CellInfo> cells = new java.util.ArrayList<>();
        cells.add(cellInfo);
        when(telephonyManager.getAllCellInfo()).thenReturn(cells);

        CellTowerLocator locator = new CellTowerLocator(context);
        assertNull(locator.getServingCell());
    }

    @Test
    public void picksStrongestSignal() throws Exception {
        when(context.getSystemService(Context.TELEPHONY_SERVICE)).thenReturn(telephonyManager);
        when(context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        CellInfoLte weak = makeLteCell(404, 79, 100, 1000, -100);
        CellInfoLte strong = makeLteCell(404, 79, 200, 2000, -70);
        java.util.List<CellInfo> cells = new java.util.ArrayList<>();
        cells.add(weak);
        cells.add(strong);
        when(telephonyManager.getAllCellInfo()).thenReturn(cells);

        CellTowerLocator locator = new CellTowerLocator(context);
        ServingCell cell = locator.getServingCell();
        assertNotNull(cell);
        assertEquals(200, cell.getLacOrTac());
        assertEquals(2000, cell.getCid());
        assertEquals(-70, cell.getSignalStrengthDbm());
    }

    private CellInfoLte makeLteCell(int mcc, int mnc, int tac, int cid, int dbm) throws Exception {
        CellInfoLte cellInfo = mock(CellInfoLte.class);
        when(cellInfo.isRegistered()).thenReturn(true);
        CellIdentityLte identity = mock(CellIdentityLte.class);
        when(identity.getMcc()).thenReturn(mcc);
        when(identity.getMnc()).thenReturn(mnc);
        when(identity.getTac()).thenReturn(tac);
        when(identity.getCi()).thenReturn(cid);
        when(cellInfo.getCellIdentity()).thenReturn(identity);
        CellSignalStrengthLte signal = mock(CellSignalStrengthLte.class);
        when(signal.getDbm()).thenReturn(dbm);
        when(cellInfo.getCellSignalStrength()).thenReturn(signal);
        return cellInfo;
    }

    @Test
    public void skipsUnavailableCellValues() throws Exception {
        when(context.getSystemService(Context.TELEPHONY_SERVICE)).thenReturn(telephonyManager);
        when(context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        CellInfoLte cellInfo = mock(CellInfoLte.class);
        when(cellInfo.isRegistered()).thenReturn(true);
        CellIdentityLte identity = mock(CellIdentityLte.class);
        when(identity.getMcc()).thenReturn(Integer.MAX_VALUE); // CellInfo.UNAVAILABLE
        when(identity.getMnc()).thenReturn(79);
        when(identity.getTac()).thenReturn(12345);
        when(identity.getCi()).thenReturn(67890);
        when(cellInfo.getCellIdentity()).thenReturn(identity);
        CellSignalStrengthLte signal = mock(CellSignalStrengthLte.class);
        when(signal.getDbm()).thenReturn(-85);
        when(cellInfo.getCellSignalStrength()).thenReturn(signal);

        java.util.List<CellInfo> cells = new java.util.ArrayList<>();
        cells.add(cellInfo);
        when(telephonyManager.getAllCellInfo()).thenReturn(cells);

        CellTowerLocator locator = new CellTowerLocator(context);
        assertNull(locator.getServingCell());
    }
}
