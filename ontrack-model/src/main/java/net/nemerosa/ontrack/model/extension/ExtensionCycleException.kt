package net.nemerosa.ontrack.model.extension

import net.nemerosa.ontrack.common.BaseException

class ExtensionCycleException(cycles: List<List<String>>) :
    BaseException("There is a cycle of dependencies between the extensions:${System.lineSeparator()}${displayCycles(cycles)}") {

    private companion object {

        fun displayCycles(cycles: List<List<String>>): String =
            cycles.joinToString("\n") { displayCycle(it) }

        fun displayCycle(sub: List<String>): String = sub.joinToString(" -> ")

    }
}
