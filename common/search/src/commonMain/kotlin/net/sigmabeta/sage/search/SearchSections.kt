package net.sigmabeta.sage.search

import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.appcomm.hasContent
import net.sigmabeta.sage.appcomm.isTerminal

/** Whether every result section has finished, with rows or with a failure. Pass to `isSettled`. */
fun allSettled(vararg sections: LCE<*>): Boolean = sections.all { it.isTerminal() }

/** Whether at least one section holds a row. Pass to `hasContent`: history is for searches that found something. */
fun anyHasContent(vararg sections: LCE<Collection<*>>): Boolean = sections.any { it.hasContent() }
