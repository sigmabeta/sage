package net.sigmabeta.sage.components

enum class LoadingType {
    PAGE,
    SQUARE,
    COVER,
    NOTIF,
    WIDE_ITEM,
    BIG_IMAGE,

    SECTION_HEADER,
    SINGLE_TEXT,
    TEXT_CAPTION,
    TEXT_IMAGE,
    TEXT_CAPTION_IMAGE,

    /** Stands in for an `ImageNameCaptionListModel` row with `RowImageShape.PAGE`: a page and two pills. */
    TEXT_CAPTION_PAGE,

    /** Stands in for a `CtaListModel` row: an icon circle and one label pill. */
    CTA,

    /** Stands in for a `LabelValueListModel` row: a label pill and a value pill. */
    LABEL_VALUE
}
