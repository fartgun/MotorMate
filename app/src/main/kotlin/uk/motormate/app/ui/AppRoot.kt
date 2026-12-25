package uk.motormate.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.motormate.app.R
import uk.motormate.app.domain.CarView
import uk.motormate.core.EntryType

/** Where each screen lives. Ids are UUIDs, so they are safe inside a route. */
object Routes {
    const val GARAGE = "garage"
    const val TIMELINE = "timeline"
    const val WORKSHOP = "workshop"
    const val MORE = "more"
    const val CARS = "cars"
    fun entry(id: String) = "entry/$id"
    fun edit(id: String) = "editEntry/$id"
    fun add(type: EntryType, job: String? = null, part: String? = null, code: String? = null, again: String? = null) =
        "addEntry/${type.name}?job=${job.orEmpty()}&part=${part.orEmpty()}&code=${code.orEmpty()}&again=${again.orEmpty()}"
    fun case(code: String) = "case/$code"
    fun cause(code: String, id: String? = null) = "cause/$code?id=${id.orEmpty()}"
    fun symptom(seriesId: String) = "symptom/$seriesId"
    const val OIL = "oil"
    const val MONEY = "money"
    const val MOT = "mot"
    const val MOT_PASTE = "motPaste"
    const val DRIVEWAY = "driveway"
    const val PRICES = "prices"
    const val JOB_MODE = "jobMode"
    const val FINISH = "finish"
    const val HISTORY = "history"
    fun mod(id: String? = null) = "mod?id=${id.orEmpty()}"
    fun batch(id: String? = null) = "batch?id=${id.orEmpty()}"
    fun job(id: String? = null) = "job?id=${id.orEmpty()}"
    fun part(id: String) = "part/$id"
    fun spec(id: String? = null) = "spec?id=${id.orEmpty()}"
    fun car(id: String? = null) = "car?id=${id.orEmpty()}"
}

private enum class Tab(val route: String, val label: String, val icon: Int) {
    GARAGE(Routes.GARAGE, "Garage", R.drawable.ic_garage),
    TIMELINE(Routes.TIMELINE, "Timeline", R.drawable.ic_timeline),
    WORKSHOP(Routes.WORKSHOP, "Workshop", R.drawable.ic_workshop),
    MORE(Routes.MORE, "More", R.drawable.ic_more),
}

@Composable
fun AppRoot(model: AppViewModel, state: UiState, quickAdd: EntryType?, quickAddDone: () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { model.messages.collect { snackbar.showSnackbar(it) } }
    Surface(Modifier.fillMaxSize(), color = LocalPalette.current.page) {
        Box {
            when {
                state !is UiState.Ready -> Unit
                state.car == null -> WelcomeScreen(model)
                else -> Screens(model, state, state.car, quickAdd, quickAddDone)
            }
            ImportQuestion(model, hasCars = (state as? UiState.Ready)?.vehicles?.isNotEmpty() == true)
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp))
        }
    }
}

@Composable
private fun Screens(model: AppViewModel, state: UiState.Ready, car: CarView, quickAdd: EntryType?, quickAddDone: () -> Unit) {
    val nav = rememberNavController()
    LaunchedEffect(quickAdd) {
        if (quickAdd != null) {
            nav.navigate(Routes.add(quickAdd)) { launchSingleTop = true }
            quickAddDone()
        }
    }
    val back: () -> Unit = { nav.popBackStack() }
    val go: (String) -> Unit = { nav.navigate(it) { launchSingleTop = true } }
    NavHost(nav, Routes.GARAGE) {
        composable(Routes.GARAGE) { val now by model.session.collectAsStateWithLifecycle(); GarageScreen(car, now?.title, go) { TabBar(nav) } }
        composable(Routes.TIMELINE) { TimelineScreen(car, go) { TabBar(nav) } }
        composable(Routes.WORKSHOP) { WorkshopScreen(model, car, go) { TabBar(nav) } }
        composable(Routes.MORE) { MoreScreen(model, car, state.settings, go) { TabBar(nav) } }
        composable(Routes.CARS) { CarsScreen(model, state.vehicles, car.vehicle, go, back) }
        withArgs("entry/{id}") { EntryScreen(model, car, it("id")!!, go, back) }
        withArgs("editEntry/{id}") { EditEntryScreen(model, car, it("id"), null, null, null, null, null, go, back) }
        withArgs("addEntry/{type}?job={job}&part={part}&code={code}&again={again}") {
            EditEntryScreen(model, car, null, EntryType.valueOf(it("type")!!), it("job"), it("part"), it("code"), it("again"), go = { r ->
                nav.navigate(r) { popUpTo(nav.currentDestination!!.id) { inclusive = true } }
            }, back = back)
        }
        withArgs("case/{code}") { CaseScreen(model, car, it("code")!!, go, back) }
        withArgs("cause/{code}?id={id}") { CauseScreen(model, car, it("code")!!, it("id"), back) }
        withArgs("symptom/{id}") { SymptomScreen(model, car, it("id")!!, go, back) }
        composable(Routes.OIL) { OilScreen(model, car, go, back) }
        composable(Routes.MONEY) { MoneyScreen(model, car, go, back) }
        composable(Routes.MOT) { Page("MOT, tax and insurance", back) { MotShelf(car, go) } }
        composable(Routes.MOT_PASTE) { MotPasteScreen(model, car, back) }
        composable(Routes.DRIVEWAY) { DrivewayScreen(model, car, back) }
        composable(Routes.JOB_MODE) { JobModeScreen(model, car, go, back) }
        composable(Routes.FINISH) {
            // Any job or mod page underneath was filled in before the work was done. Going back to it and saving would undo the result.
            FinishScreen(model, car, done = { id -> nav.navigate(Routes.entry(id)) { popUpTo(Routes.GARAGE) } }, back)
        }
        composable(Routes.HISTORY) { HistoryScreen(model, car, back) }
        withArgs("mod?id={id}") { ModScreen(model, car, it("id"), go, back) }
        withArgs("batch?id={id}") { BatchScreen(model, car, it("id"), back) }
        composable(Routes.PRICES) { PricesScreen(model, car, back) }
        withArgs("job?id={id}") { JobScreen(model, car, it("id"), go, back) }
        withArgs("part/{id}") { PartScreen(model, car, it("id")!!, go, back) }
        withArgs("spec?id={id}") { SpecScreen(model, car, it("id"), back) }
        withArgs("car?id={id}") { r -> EditCarScreen(model, state.vehicles.firstOrNull { it.id == r("id") }, back) }
    }
}

private fun NavGraphBuilder.withArgs(route: String, screen: @Composable ((String) -> String?) -> Unit) =
    composable(route) { entry -> screen { name -> entry.arguments?.getString(name)?.ifEmpty { null } } }

@Composable
private fun TabBar(nav: NavHostController) {
    val here by nav.currentBackStackEntryAsState()
    NavigationBar(containerColor = LocalPalette.current.panel) {
        Tab.entries.forEach { tab ->
            NavigationBarItem(
                selected = here?.destination?.route == tab.route,
                onClick = {
                    nav.navigate(tab.route) {
                        popUpTo(Routes.GARAGE) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = { Icon(painterResource(tab.icon), null) },
                label = { Text(tab.label) },
            )
        }
    }
}
