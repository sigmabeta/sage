package net.sigmabeta.sage.ui

import androidx.compose.ui.graphics.vector.ImageVector
import net.sigmabeta.sage.ui.icons.IcAdd24dp
import net.sigmabeta.sage.ui.icons.IcAlbum24dp
import net.sigmabeta.sage.ui.icons.IcAndroid24dp
import net.sigmabeta.sage.ui.icons.IcArrowBack24dp
import net.sigmabeta.sage.ui.icons.IcArrowForward24dp
import net.sigmabeta.sage.ui.icons.IcBarChart24dp
import net.sigmabeta.sage.ui.icons.IcBedtime24dp
import net.sigmabeta.sage.ui.icons.IcCenterFocusStrong24dp
import net.sigmabeta.sage.ui.icons.IcCheck24dp
import net.sigmabeta.sage.ui.icons.IcCheckCircle24dp
import net.sigmabeta.sage.ui.icons.IcCheckCircleOutline24dp
import net.sigmabeta.sage.ui.icons.IcClear24dp
import net.sigmabeta.sage.ui.icons.IcCloudDone24dp
import net.sigmabeta.sage.ui.icons.IcCloudOff24dp
import net.sigmabeta.sage.ui.icons.IcComputer24dp
import net.sigmabeta.sage.ui.icons.IcCrossOut24dp
import net.sigmabeta.sage.ui.icons.IcCrossOutError24dp
import net.sigmabeta.sage.ui.icons.IcCrossOutMenu24dp
import net.sigmabeta.sage.ui.icons.IcDateRange24dp
import net.sigmabeta.sage.ui.icons.IcDelete24dp
import net.sigmabeta.sage.ui.icons.IcDescription24dp
import net.sigmabeta.sage.ui.icons.IcEdit24dp
import net.sigmabeta.sage.ui.icons.IcError24dp
import net.sigmabeta.sage.ui.icons.IcFavoriteEmpty
import net.sigmabeta.sage.ui.icons.IcFavoriteFilled
import net.sigmabeta.sage.ui.icons.IcHome24dp
import net.sigmabeta.sage.ui.icons.IcKeyboardArrowDown24dp
import net.sigmabeta.sage.ui.icons.IcLibraryMusic24dp
import net.sigmabeta.sage.ui.icons.IcList24dp
import net.sigmabeta.sage.ui.icons.IcLock24dp
import net.sigmabeta.sage.ui.icons.IcMemory24dp
import net.sigmabeta.sage.ui.icons.IcMenu24dp
import net.sigmabeta.sage.ui.icons.IcMoreVert24dp
import net.sigmabeta.sage.ui.icons.IcMusicNote24dp
import net.sigmabeta.sage.ui.icons.IcOutlineCloudDownload24dp
import net.sigmabeta.sage.ui.icons.IcPause24dp
import net.sigmabeta.sage.ui.icons.IcPerson24dp
import net.sigmabeta.sage.ui.icons.IcPlayArrow24dp
import net.sigmabeta.sage.ui.icons.IcPlayCircleFilled24
import net.sigmabeta.sage.ui.icons.IcQueueMusic24dp
import net.sigmabeta.sage.ui.icons.IcRefresh24dp
import net.sigmabeta.sage.ui.icons.IcRemove24dp
import net.sigmabeta.sage.ui.icons.IcRepeat24dp
import net.sigmabeta.sage.ui.icons.IcRepeatOne24dp
import net.sigmabeta.sage.ui.icons.IcSave24dp
import net.sigmabeta.sage.ui.icons.IcSearch24dp
import net.sigmabeta.sage.ui.icons.IcSettings24dp
import net.sigmabeta.sage.ui.icons.IcShuffle24dp
import net.sigmabeta.sage.ui.icons.IcSkipNext24dp
import net.sigmabeta.sage.ui.icons.IcSkipPrevious24dp
import net.sigmabeta.sage.ui.icons.IcSmartphone24dp
import net.sigmabeta.sage.ui.icons.IcTagBlack24dp
import net.sigmabeta.sage.ui.icons.IcVisibility24dp
import net.sigmabeta.sage.ui.icons.IcVisibilityOff24dp
import net.sigmabeta.sage.ui.icons.IcWarning24dp
import net.sigmabeta.sage.ui.icons.IcZoomIn24dp

fun Icon.vector(): ImageVector = when (this) {
    is Icon.Album -> SageMaterialVectors.IcAlbum24dp
    is Icon.Android -> SageMaterialVectors.IcAndroid24dp
    is Icon.Back -> SageMaterialVectors.IcArrowBack24dp
    is Icon.Bedtime -> SageMaterialVectors.IcBedtime24dp
    is Icon.Browse -> SageMaterialVectors.IcList24dp
    is Icon.Calendar -> SageMaterialVectors.IcDateRange24dp
    is Icon.Caret -> SageMaterialVectors.IcKeyboardArrowDown24dp
    is Icon.Check -> SageMaterialVectors.IcCheck24dp
    is Icon.CheckCircle -> SageMaterialVectors.IcCheckCircle24dp
    is Icon.CheckCircleOutline -> SageMaterialVectors.IcCheckCircleOutline24dp
    is Icon.Chip -> SageMaterialVectors.IcMemory24dp
    is Icon.Clear -> SageMaterialVectors.IcClear24dp
    is Icon.CloudOff -> SageMaterialVectors.IcCloudOff24dp
    is Icon.Computer -> SageMaterialVectors.IcComputer24dp
    is Icon.Delete -> SageMaterialVectors.IcDelete24dp
    is Icon.CrossOut -> SageMaterialVectors.IcCrossOut24dp()
    is Icon.CrossOutError -> SageMaterialVectors.IcCrossOutError24dp()
    is Icon.CrossOutMenu -> SageMaterialVectors.IcCrossOutMenu24dp()
    is Icon.Description -> SageMaterialVectors.IcDescription24dp
    is Icon.Difficulty -> SageMaterialVectors.IcBarChart24dp
    is Icon.Edit -> SageMaterialVectors.IcEdit24dp
    is Icon.Error -> SageMaterialVectors.IcError24dp
    is Icon.Forward -> SageMaterialVectors.IcArrowForward24dp
    is Icon.Highlight -> SageMaterialVectors.IcCenterFocusStrong24dp
    is Icon.Home -> SageMaterialVectors.IcHome24dp
    is Icon.FavoriteEmpty -> SageMaterialVectors.IcFavoriteEmpty
    is Icon.FavoriteFilled -> SageMaterialVectors.IcFavoriteFilled
    is Icon.Library -> SageMaterialVectors.IcLibraryMusic24dp
    is Icon.Lock -> SageMaterialVectors.IcLock24dp
    is Icon.Menu -> SageMaterialVectors.IcMenu24dp
    is Icon.Minus -> SageMaterialVectors.IcRemove24dp
    is Icon.MusicNote -> SageMaterialVectors.IcMusicNote24dp
    is Icon.OfflineFilled -> SageMaterialVectors.IcCloudDone24dp
    is Icon.OfflineOutline -> SageMaterialVectors.IcOutlineCloudDownload24dp
    is Icon.Overflow -> SageMaterialVectors.IcMoreVert24dp
    is Icon.Pause -> SageMaterialVectors.IcPause24dp
    is Icon.Person -> SageMaterialVectors.IcPerson24dp
    is Icon.Play -> SageMaterialVectors.IcPlayArrow24dp
    is Icon.Plus -> SageMaterialVectors.IcAdd24dp
    is Icon.QueueMusic -> SageMaterialVectors.IcQueueMusic24dp
    is Icon.Refresh -> SageMaterialVectors.IcRefresh24dp
    is Icon.Repeat -> SageMaterialVectors.IcRepeat24dp
    is Icon.RepeatOne -> SageMaterialVectors.IcRepeatOne24dp
    is Icon.Save -> SageMaterialVectors.IcSave24dp
    is Icon.Search -> SageMaterialVectors.IcSearch24dp
    is Icon.SearchYoutube -> SageMaterialVectors.IcPlayCircleFilled24
    is Icon.Settings -> SageMaterialVectors.IcSettings24dp
    is Icon.Shuffle -> SageMaterialVectors.IcShuffle24dp
    is Icon.SkipNext -> SageMaterialVectors.IcSkipNext24dp
    is Icon.SkipPrevious -> SageMaterialVectors.IcSkipPrevious24dp
    is Icon.Smartphone -> SageMaterialVectors.IcSmartphone24dp
    is Icon.Tag -> SageMaterialVectors.IcTagBlack24dp
    is Icon.Visibility -> SageMaterialVectors.IcVisibility24dp
    is Icon.VisibilityOff -> SageMaterialVectors.IcVisibilityOff24dp
    is Icon.Warning -> SageMaterialVectors.IcWarning24dp
    is Icon.ZoomIn -> SageMaterialVectors.IcZoomIn24dp
}
